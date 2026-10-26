package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.AnswerCheck;
import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.llm.LlmCall;
import com.careerguidance.backend.llm.LlmUse;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MoreRequest;
import com.careerguidance.backend.conversation.PassageNumbers;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.conversation.PromptBuilder.Prompt;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

/**
 * The default flow, and FR-03 as it was built: retrieve; if nothing clears the threshold, the fixed not-covered reply
 * (with the nearest topic, item T2) with an empty grounding record and no model call (G-e point 2); otherwise the grounded prompt, the model and the
 * sanity check (G-e point 6). Moved here unchanged by item B3 so the existing tests keep proving FR-03 while the
 * engine grows around it.
 *
 * <p>Answers cite their passages by number (item T1; Decision 66): the markers are checked against the numbers the prompt
 * showed, and the grounding record also lists the carried passages an answer cites. "Tell me more" (item X2) makes no new
 * retrieval: it asks the model to say more from the passages already in the conversation.
 *
 * <p>Nothing about the question or the answer is logged.
 */
@Component
public class GuidanceFlow implements Flow {

    private static final Logger log = LoggerFactory.getLogger(GuidanceFlow.class);

    private final RetrievalService retrieval;
    private final NotCoveredReplies notCovered;
    private final PromptBuilder prompts;
    private final GenerationClient generation;
    private final GenerationGuard guard;
    private final AssistantProperties settings;

    public GuidanceFlow(RetrievalService retrieval, NotCoveredReplies notCovered, PromptBuilder prompts,
            GenerationClient generation, GenerationGuard guard, AssistantProperties settings) {
        this.retrieval = retrieval;
        this.notCovered = notCovered;
        this.prompts = prompts;
        this.generation = generation;
        this.guard = guard;
        this.settings = settings;
    }

    @Override
    public String name() {
        return "guidance";
    }

    @Override
    public Reply handle(TurnContext turn) {
        return respond(turn, true);
    }

    /**
     * The grounded answer with no question back about which career is meant: for a flow that composes the question itself
     * (item G2's reflection), where asking "Do you mean ...?" would make no sense.
     */
    Reply answer(TurnContext turn) {
        return respond(turn, false);
    }

    private Reply respond(TurnContext turn, boolean mayAsk) {
        Retrieval found = retrieval.retrieve(turn.searchVectors());
        if (!found.covered()) {
            log.info("Question not covered: no passage cleared the threshold; no model call made");
            return notCovered.compose(found, turn.detection());
        }
        Reply clarifying = mayAsk ? clarify(turn, found) : null;
        if (clarifying != null) {
            return clarifying;
        }
        return generateAnswer(turn, found, null);
    }

    /**
     * The answer to a question about the student's own CV review (item G4): the same grounded answer, with the review in the
     * prompt as data between [review] and [/review]. The passages are the caller's choice, since a question about a review
     * is not one the similarity threshold should judge.
     */
    Reply coach(TurnContext turn, Retrieval found, String reviewBlock) {
        return generateAnswer(turn, found, reviewBlock);
    }

    private Reply generateAnswer(TurnContext turn, Retrieval found, String reviewBlock) {
        Prompt prompt = prompts.composeWith(turn.question(), found.passages(), turn.history(), turn.stable(),
                retrieval.passagesByKey(prompts.carriedPassageKeys(turn.history())), reviewBlock);
        return answerTo(turn, prompt, Grounding.of(found), null);
    }

    /**
     * The answer to a prompt a flow composed itself (items G2 and G3 choose their own passages and send their own request): the
     * model's reply, generated under the guard, its markers checked against the numbers the prompt showed, and the grounding
     * record of what the answer was built from.
     *
     * @param retrieved the passages the prompt shows as this turn's own, as a grounding record
     * @param maxTokens the cap on the reply, or null for the usual answer's
     */
    Reply answerTo(TurnContext turn, Prompt prompt, Grounding retrieved, Integer maxTokens) {
        return replyOf(prompt, write(turn, prompt, maxTokens), retrieved);
    }

    /** The model's reply to a prompt, checked: generated under the guard, with its markers tested against the numbers shown. */
    AnswerCheck.Checked write(TurnContext turn, Prompt prompt, Integer maxTokens) {
        return write(turn, prompt, maxTokens, LlmUse.CHAT);
    }

    /** As above, for a call counted under {@code use} (an interview question is INTERVIEW, not CHAT). */
    AnswerCheck.Checked write(TurnContext turn, Prompt prompt, Integer maxTokens, LlmUse use) {
        long started = System.nanoTime();
        Generation generated = generate(turn.userId(), turn.listener(), prompt.messages(), maxTokens, use);
        AnswerCheck.Checked answer = AnswerCheck.check(generated, knownNumbers(prompt));
        log.info("Answer generated in {} ms: {} prompt tokens, {} generated, stop reason {}",
                (System.nanoTime() - started) / 1_000_000, generated.promptTokens(), generated.generatedTokens(),
                generated.doneReason());
        return answer;
    }

    /**
     * The model's reply to a prompt a flow composed, checked with the markers it may use (none, and every marker goes) and generated for
     * a student outside any turn context: a stronger version of an interview answer (Decision 83(e)) is neither a question nor a turn.
     */
    AnswerCheck.Checked writeFor(long userId, TurnListener listener, Prompt prompt, Integer maxTokens, Set<Integer> known,
            LlmUse use) {
        return AnswerCheck.check(generate(userId, listener, prompt.messages(), maxTokens, use), known);
    }

    /** A checked answer as the reply to store: its notes (the first passage number, the markers it kept) and its grounding. */
    Reply replyOf(Prompt prompt, AnswerCheck.Checked answer, Grounding retrieved) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        if (!retrieved.passages().isEmpty()) {
            meta.put(PassageNumbers.FIRST, prompt.firstNumber());
        }
        recordCitations(meta, prompt, answer);
        return new Reply(answer.text(), retrieved.withCarried(citedCarried(prompt, answer)), meta, null);
    }

    /** The markers a text may use in an answer to this prompt: the numbers it showed, or none when citations are off. */
    Set<Integer> numbersShownIn(Prompt prompt) {
        return knownNumbers(prompt);
    }

    /**
     * Which career is meant (item U4), asked with no model call: the message names no career, no career is in focus, and the
     * best passages are the profiles of two or more different careers about equally near. The choices are buttons; pressing
     * one asks the same question about that career. Null when the question is clear enough to answer, or is not about a
     * career at all (a comparison, or a request for recommendations, has its own tool).
     */
    private Reply clarify(TurnContext turn, Retrieval found) {
        AssistantProperties.Clarify clarify = settings.clarify();
        if (!clarify.enabled() || turn.entities().namesCareer() || !turn.entities().ordinalCareerIds().isEmpty()
                || turn.state().focusCareerId() != null
                || turn.detection().intent() == Intent.COMPARE || turn.detection().intent() == Intent.RECOMMEND) {
            return null;
        }
        List<RetrievalService.RetrievedPassage> passages = found.passages();
        if (passages.isEmpty() || !profileCareer(passages.get(0)).isPresent()) {
            return null;
        }
        double floor = passages.get(0).similarity() - clarify.margin();
        List<String> careers = new ArrayList<>();
        for (RetrievalService.RetrievedPassage passage : passages) {
            String career = profileCareer(passage).orElse(null);
            if (career != null && passage.similarity() >= floor && !careers.contains(career)
                    && turn.careerTitles().containsKey(career)) {
                careers.add(career);
            }
        }
        if (careers.size() < 2) {
            return null;
        }
        List<String> offered = careers.subList(0, Math.min(careers.size(), clarify.maxOptions()));
        List<String> titles = offered.stream().map(id -> turn.careerTitles().get(id)).toList();
        String question = "Do you mean " + String.join(", ", titles.subList(0, titles.size() - 1)) + " or "
                + titles.getLast() + "?";
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("clarify", true);
        meta.put("actions", offered.stream().map(id -> NextStep.choice(id, turn.careerTitles().get(id)).toMap()).toList());
        log.info("Question names no career and {} careers are equally near; asked which is meant, no model call", offered.size());
        return new Reply(question, new Grounding(found.kbVersion(), List.of()), meta, null);
    }

    /** The career a passage belongs to when it is from a career profile document ({@code profile-c014} is C014). */
    private static java.util.Optional<String> profileCareer(RetrievalService.RetrievedPassage passage) {
        String document = passage.documentId();
        return document.startsWith("profile-c") ? java.util.Optional.of(document.substring("profile-".length()).toUpperCase())
                : java.util.Optional.empty();
    }

    /**
     * "Tell me more" (item X2; Decision 66(g)): no retrieval and no intent. The model is sent the fixed request after the
     * conversation, under the larger cap, and answers from the passages already in it. The grounding record is the previous
     * answer's passages plus any carried passage this answer cites. Null when the previous answer's passages can no longer
     * be loaded, so the caller can say so instead of letting the model answer from nothing.
     *
     * @param history the whole conversation; its latest message is the answer to extend, already checked by the caller
     * @param stable the student block, memory block and summary the conversation's turns carry (items P1, M3, M1)
     */
    Reply more(long userId, List<Message> history, PromptBuilder.Stable stable, TurnListener listener) {
        Prompt prompt = prompts.composeMoreWith(history, stable, retrieval.passagesByKey(prompts.moreSourceKeys(history)));
        if (prompt == null) {
            return null;
        }
        long started = System.nanoTime();
        Generation generated = generate(userId, listener, prompt.messages(), settings.answer().moreMaxTokens(), LlmUse.CHAT);
        AnswerCheck.Checked answer = AnswerCheck.check(generated, knownNumbers(prompt));
        log.info("Longer answer generated in {} ms: {} prompt tokens, {} generated, stop reason {}",
                (System.nanoTime() - started) / 1_000_000, generated.promptTokens(), generated.generatedTokens(),
                generated.doneReason());
        Grounding previous = history.getLast().getGrounding();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put(MoreRequest.MARK, true);
        recordCitations(meta, prompt, answer);
        Grounding grounding = new Grounding(previous.kbVersion(), previous.retrieved()).withCarried(citedCarried(prompt, answer));
        return new Reply(answer.text(), grounding, meta, null);
    }

    private Generation generate(long userId, TurnListener listener, List<ChatMessage> messages, Integer maxTokens, LlmUse use) {
        return guard.generate(userId, () -> listener.status(TurnListener.Step.QUEUED), () -> {
            listener.status(TurnListener.Step.WRITING);
            return LlmCall.as(use, userId, () -> maxTokens == null ? generation.generate(messages, listener::delta)
                    : generation.generate(messages, listener::delta, maxTokens));
        });
    }

    /** The numbers a marker may use; with citations off, none, so every marker is taken out. */
    private Set<Integer> knownNumbers(Prompt prompt) {
        return settings.citations().enabled() ? prompt.known() : Set.of();
    }

    /** Each marker the answer kept, with its passage and whether that passage was this turn's or carried (Decision 66(d)). */
    private void recordCitations(Map<String, Object> meta, Prompt prompt, AnswerCheck.Checked answer) {
        if (!settings.citations().enabled()) {
            return;
        }
        List<Map<String, Object>> citations = new ArrayList<>();
        for (int number : answer.cited()) {
            Prompt.Shown shown = prompt.shown().get(number);
            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("n", number);
            citation.put("passage", shown.passage().passageId());
            citation.put("from", shown.current() ? "current" : "carried");
            citations.add(citation);
        }
        meta.put(MoreRequest.CITATIONS, citations);
        if (answer.removed() > 0) {
            meta.put("citations_removed", answer.removed());
        }
    }

    /** The passages of earlier turns that the answer cites, for the grounding record (Decision 66(e)). */
    private static List<Grounding.Passage> citedCarried(Prompt prompt, AnswerCheck.Checked answer) {
        List<Grounding.Passage> cited = new ArrayList<>();
        for (int number : answer.cited()) {
            Prompt.Shown shown = prompt.shown().get(number);
            if (!shown.current()) {
                cited.add(shown.passage());
            }
        }
        return cited;
    }
}
