package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.ChatModel;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.PassageNumbers;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.llm.LlmCall;
import com.careerguidance.backend.llm.LlmUse;
import com.careerguidance.backend.llm.StopSignal;

/**
 * One guidance turn of the assistant in version 2 (v2 plan 6.5; Decision 92(a)), after the screen ({@link InputScreen}) has let the
 * message through:
 * <ol>
 * <li><b>context</b>: the rules, the student block, the memory block and, once turns have been dropped, their summary; then the
 *     earlier turns as they were sent ({@link TurnHistory}); then the message;</li>
 * <li><b>the model with tools</b>, streaming: it answers, or calls tools and answers, in at most {@code app.assistant.tools.max-rounds}
 *     rounds of tool calls; a last round with no tools offered makes it answer;</li>
 * <li><b>the check</b> ({@link AnswerChecks}), with no model call;</li>
 * <li>the reply, with its grounding, notes, cards, buttons and trace, which the conversation service stores.</li>
 * </ol>
 * The whole turn runs inside the student's place in the generation guard (one turn in flight per student), and each round takes a
 * place among the platform's model calls. {@code raise_concern} ends the turn with the fixed crisis reply, whatever the model wrote.
 *
 * <p>Nothing about the question or the answer is logged; the log says how many rounds and which tools, never their arguments.
 */
@Component
public class AssistantTurn {

    private static final Logger log = LoggerFactory.getLogger(AssistantTurn.class);

    /** Said when every sentence of an answer was one the rules forbid and the question was not about pay. */
    static final String NOTHING_SOURCED = "I couldn't put together an answer I can back with a source. Could you ask it another way, "
            + "or tell me a little more about what you need?";

    /** Said to the model before the round that offers no tools. */
    static final String LAST_ROUND = "No more tools can be called for this message. Answer the student's latest message in full "
            + "now, from what the tools have returned and the conversation, following the rules above. A button or card you added "
            + "is shown under your answer and does not answer the message.";

    private final ChatModel model;
    private final AssistantToolbox toolbox;
    private final GenerationGuard guard;
    private final StudentContext student;
    private final MemoryContext memoryContext;
    private final RollingSummary summaries;
    private final FixedReplies fixed;
    private final RetrievalRules rules;
    private final AssistantProperties settings;

    public AssistantTurn(ChatModel model, AssistantToolbox toolbox, GenerationGuard guard, StudentContext student,
            MemoryContext memoryContext, RollingSummary summaries, FixedReplies fixed, RetrievalRules rules,
            AssistantProperties settings) {
        this.model = model;
        this.toolbox = toolbox;
        this.guard = guard;
        this.student = student;
        this.memoryContext = memoryContext;
        this.summaries = summaries;
        this.fixed = fixed;
        this.rules = rules;
        this.settings = settings;
    }

    /**
     * @param userId the signed-in student, from the token
     * @param state the conversation's state, its notes already chosen
     * @param question the student's message, stripped
     * @param history the conversation's stored messages, oldest first
     * @param screened what the screen found in the message (it was not distress)
     */
    public Reply run(long userId, long conversationId, ConversationState state, String question, List<Message> history,
            InputScreen.Screened screened, TurnListener listener) {
        return run(userId, conversationId, state, question, history, screened, listener, null);
    }

    /**
     * As above, for a step of a flow the model leads (Decision 95(f)): {@code lead} is the flow's instructions, which follow the rules
     * and the blocks in the system message, so everything else about the turn is guidance's.
     */
    public Reply run(long userId, long conversationId, ConversationState state, String question, List<Message> history,
            InputScreen.Screened screened, TurnListener listener, String lead) {
        listener.status(TurnListener.Step.THINKING);
        TurnHistory.Window window = TurnHistory.of(history, settings.prompt().historyTokens(), settings.prompt().keepAfterDrop());
        PromptBuilder.Stable stable = new PromptBuilder.Stable(student.blockFor(userId), memoryContext.blockFor(userId, state),
                summaries.covering(userId, conversationId, history, window.droppedExchanges()));
        List<Map<String, Object>> messages = new ArrayList<>();
        String system = AssistantPrompt.system(stable);
        messages.add(TurnHistory.message("system", lead == null ? system : system + "\n\n" + lead));
        messages.addAll(window.messages());
        messages.add(TurnHistory.message("user", InputScreen.neutralise(question)));

        AssistantToolbox.Session session = new AssistantToolbox.Session(userId, state, window.nextPassage(), window.nextWeb());
        List<Map<String, Object>> trace = new ArrayList<>();
        int maxRounds = settings.tools().maxRounds();
        ChatModel.Round answer = null;
        try {
        for (int round = 0; round <= maxRounds; round++) {
            // the student's Stop, between rounds: a web search already sent has finished, and its result is not used (E3 plan §6)
            StopSignal.check("");
            List<Map<String, Object>> offered = round < maxRounds ? toolbox.definitions() : List.of();
            // the last round is offered no tools; told so, the model answers instead of returning nothing (found in Sprint 3's
            // real-model pass: a broad question used all four rounds and the fifth came back empty). Sent for that call only.
            List<Map<String, Object>> sent = messages;
            if (offered.isEmpty() && round > 0) {
                sent = new ArrayList<>(messages);
                sent.add(TurnHistory.message("system", LAST_ROUND));
            }
            ChatModel.Round result = ask(userId, sent, offered, listener);
            if (!result.callsTools() && result.content().isBlank()) {
                log.info("Round {} came back empty: finish {}, {} tokens written", round, result.finishReason(),
                        result.completionTokens());
            }
            if (!result.callsTools() && result.content().isBlank() && !trace.isEmpty() && !offered.isEmpty()) {
                // after a tool (often open, whose button it takes for the answer) the model may stop with nothing to say; asked
                // once more, told to answer and offered no tools, it writes the answer (Sprint 3's real-model pass)
                List<Map<String, Object>> retry = new ArrayList<>(messages);
                retry.add(TurnHistory.message("system", LAST_ROUND));
                result = ask(userId, retry, List.of(), listener);
            }
            if (!result.callsTools() || round == maxRounds) {
                answer = result;
                break;
            }
            // a round whose calls only add a button or a card, written beside an answer, is that answer: the text stays on the
            // screen and no further call is made (Sprint 3's real-model pass: the model answered in full beside open, the text
            // was withdrawn as a preamble, and the next round said only that a button was there)
            boolean answeredBeside = !result.content().isBlank()
                    && result.toolCalls().stream().allMatch(call -> AssistantToolbox.ADDS_A_CARD.contains(call.name()));
            if (!result.content().isEmpty() && !answeredBeside) {
                listener.reset();
            }
            Map<String, Object> stored = runRound(round, result, messages, session, listener);
            trace.add(stored);
            if (session.concern) {
                log.info("The assistant raised a concern; the fixed support reply is sent");
                return fixed.distress().withMeta(Map.of("tool", AssistantToolbox.RAISE_CONCERN, "covered", true, "actions", List.of()));
            }
            if (answeredBeside) {
                // stored without its text, so a later turn replays the answer once, after the round
                stored.put("content", "");
                answer = new ChatModel.Round(result.content(), "stop", List.of(), result.promptTokens(), result.cachedTokens(),
                        result.completionTokens());
                break;
            }
            listener.status(TurnListener.Step.WRITING);
        }
        } catch (StopSignal.Stopped stopped) {
            log.info("Guidance turn stopped by the student after {} tool round(s)", trace.size());
            return stoppedReply(stopped.written(), session, window, trace, screened);
        }
        log.info("Guidance turn answered after {} tool round(s), tools {}", trace.size(), session.called);
        return replyOf(answer, session, window, trace, screened);
    }

    /** Said for an answer stopped before any word of it was written (E3 plan §6). */
    static final String STOPPED_BEFORE = "Stopped before an answer was written.";

    /**
     * The part of the answer written before the student's Stop, through the same check as any answer (unsourced Kenyan figures and
     * unknown markers removed), marked stopped so it can be regenerated; with nothing written, the platform's own sentence.
     */
    private Reply stoppedReply(String written, AssistantToolbox.Session session, TurnHistory.Window window,
            List<Map<String, Object>> trace, InputScreen.Screened screened) {
        Reply reply;
        if (written == null || written.isBlank()) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("turn", 2);
            meta.put("actions", List.of());
            reply = new Reply(STOPPED_BEFORE, new Grounding(rules.kbVersion(), List.of()), meta, session.state, trace);
        } else {
            reply = replyOf(new ChatModel.Round(written, "stop", List.of(), 0, 0, 0), session, window, trace, screened);
            if (reply.meta().get("actions") instanceof List<?> actions && !actions.isEmpty()) {
                // follow-up questions and buttons are offered by a finished answer only
                reply = reply.withMeta(Map.of("actions", List.of()));
            }
        }
        return reply.withMeta(Map.of(Message.STOPPED, true));
    }

    /** One call to the model, in a place among the platform's model calls, counted as a chat call for this student. */
    private ChatModel.Round ask(long userId, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
            TurnListener listener) {
        return guard.generate(userId, () -> listener.status(TurnListener.Step.QUEUED),
                () -> LlmCall.as(LlmUse.CHAT, userId,
                        () -> model.round(List.copyOf(messages), tools, settings.answer().maxTokens(), listener::delta)));
    }

    /** Runs a round's tool calls, adds the round to the prompt, and returns it as it is stored in the trace. */
    private Map<String, Object> runRound(int round, ChatModel.Round result, List<Map<String, Object>> messages,
            AssistantToolbox.Session session, TurnListener listener) {
        List<Map<String, Object>> calls = new ArrayList<>();
        List<Map<String, Object>> toolCalls = new ArrayList<>();
        List<Map<String, Object>> results = new ArrayList<>();
        int index = 0;
        for (ChatModel.ToolCall call : result.toolCalls()) {
            String id = call.id() == null || call.id().isBlank() ? "call_" + round + "_" + index : call.id();
            index++;
            String arguments = call.arguments() == null || call.arguments().isBlank() ? "{}" : call.arguments();
            String output = toolbox.run(new ChatModel.ToolCall(id, call.name(), arguments), session, listener);
            toolCalls.add(TurnHistory.toolCall(id, call.name(), arguments));
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("role", "tool");
            tool.put("tool_call_id", id);
            tool.put("content", output);
            results.add(tool);
            Map<String, Object> stored = new LinkedHashMap<>();
            stored.put("id", id);
            stored.put("name", call.name());
            stored.put("arguments", arguments);
            stored.put("result", output);
            calls.add(stored);
        }
        Map<String, Object> assistant = new LinkedHashMap<>();
        assistant.put("role", "assistant");
        assistant.put("content", result.content());
        assistant.put("tool_calls", toolCalls);
        messages.add(assistant);
        messages.addAll(results);
        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("content", result.content());
        stored.put("calls", calls);
        return stored;
    }

    /** The checked answer as the reply to store. */
    private Reply replyOf(ChatModel.Round answer, AssistantToolbox.Session session, TurnHistory.Window window,
            List<Map<String, Object>> trace, InputScreen.Screened screened) {
        Map<Integer, Grounding.Passage> passages = new LinkedHashMap<>(window.shownPassages());
        passages.putAll(session.passages);
        Map<Integer, Grounding.WebSource> web = new LinkedHashMap<>(window.shownWeb());
        web.putAll(session.web);
        Set<String> urls = new LinkedHashSet<>();
        web.values().forEach(source -> urls.add(source.url()));
        AnswerChecks.Checked checked = AnswerChecks.check(answer.content(), "length".equals(answer.finishReason()),
                passages.keySet(), web.keySet(), urls, screened.pay());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("turn", 2);
        meta.put("covered", !(session.knowledgeBaseMissed && session.passages.isEmpty()));
        if (session.nearestCategory != null) {
            meta.put("nearest_category", session.nearestCategory);
        }
        if (!session.called.isEmpty()) {
            meta.put("tools", List.copyOf(new LinkedHashSet<>(session.called)));
        }
        if (screened.pay()) {
            meta.put("pay", true);
        }
        if (!checked.removed().isEmpty()) {
            meta.put("removed", checked.removed());
        }
        if (checked.text().isEmpty()) {
            // every sentence was one the rules forbid; the platform says so in its own words
            Reply refused = screened.pay() ? fixed.payAndDemand() : new Reply(NOTHING_SOURCED, new Grounding(rules.kbVersion(),
                    List.of()));
            meta.put("actions", List.of());
            return refused.withMeta(meta).withState(session.state);
        }
        if (!session.passages.isEmpty()) {
            meta.put(PassageNumbers.FIRST, session.passages.keySet().iterator().next());
        }
        List<Map<String, Object>> citations = new ArrayList<>();
        List<Grounding.Passage> carried = new ArrayList<>();
        for (int number : checked.citedPassages()) {
            boolean current = session.passages.containsKey(number);
            Grounding.Passage passage = passages.get(number);
            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("n", number);
            citation.put("passage", passage.passageId());
            citation.put("from", current ? "current" : "carried");
            citations.add(citation);
            if (!current) {
                carried.add(passage);
            }
        }
        meta.put("citations", citations);
        meta.put("web_citations", checked.citedWeb());

        List<Grounding.WebSource> webRecord = new ArrayList<>(session.web.values());
        for (int number : checked.citedWeb()) {
            if (!session.web.containsKey(number)) {
                webRecord.add(web.get(number));
            }
        }
        Grounding grounding = new Grounding(rules.kbVersion(), new ArrayList<>(session.passages.values()), session.uses, webRecord)
                .withCarried(carried);

        List<Map<String, Object>> actions = new ArrayList<>();
        session.actions.forEach(step -> actions.add(step.toMap()));
        checked.followUps().forEach(question -> actions.add(NextStep.say(question).toMap()));
        meta.put("actions", actions);
        if (!session.cards.isEmpty()) {
            meta.put("cards", session.cards.stream().map(Card::toMap).toList());
        }
        return new Reply(checked.text(), grounding, meta, session.state, trace);
    }
}
