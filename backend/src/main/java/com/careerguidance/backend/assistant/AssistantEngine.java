package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MoreNotAvailableException;
import com.careerguidance.backend.conversation.MoreRequest;
import com.careerguidance.backend.conversation.RewriteNotAvailableException;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * Runs one turn of the assistant (design record 3.1): understand, decide, act, answer. Understanding is the entities
 * the message names (item U2), the conversation state it continues (item U3) and its intent (item U1); the decision is
 * a fixed reply for distress (item T4) or for pay and demand (item T5), or a tool chosen by rule (items A1a to A1e), or the
 * guidance flow, which tailors its answer to the student (items P1, P2). One assistant with flows and server-side tools,
 * which is not multi-agent.
 *
 * <p>The turn runs inside the generation guard (NFR-11): one in flight per student, a small bounded queue, a fast
 * refusal when full. The conversation's history is read inside it, so a turn sees every answer before it.
 *
 * <p>Memory (items M1 and M3; Decision 80): at a conversation's first turn with memory on, the notes its prompt will carry are
 * chosen and recorded in its state; every turn carries those notes and the summary of the turns its prompt drops. A career
 * that takes the focus is remembered for later conversations, and "remember that ..." is offered back for the student's click.
 */
@Service
public class AssistantEngine {

    private final GenerationGuard guard;
    private final MessageRepository messages;
    private final EmbeddingClient embeddings;
    private final EntityVocabulary vocabulary;
    private final StudentContext student;
    private final IntentRouter router;
    private final FixedReplies fixed;
    private final GuidanceFlow guidance;
    private final AssistantTools tools;
    private final AssistantFlows flows;
    private final AssistantProperties settings;
    private final MemoryContext memoryContext;
    private final RollingSummary summaries;
    private final RememberRule remember;
    private final MemoryStore memory;

    public AssistantEngine(GenerationGuard guard, MessageRepository messages, EmbeddingClient embeddings,
            EntityVocabulary vocabulary, StudentContext student, IntentRouter router, FixedReplies fixed, GuidanceFlow guidance,
            AssistantTools tools, AssistantFlows flows, AssistantProperties settings, MemoryContext memoryContext,
            RollingSummary summaries, RememberRule remember, MemoryStore memory) {
        this.guard = guard;
        this.messages = messages;
        this.embeddings = embeddings;
        this.vocabulary = vocabulary;
        this.student = student;
        this.router = router;
        this.fixed = fixed;
        this.guidance = guidance;
        this.tools = tools;
        this.flows = flows;
        this.settings = settings;
        this.memoryContext = memoryContext;
        this.summaries = summaries;
        this.remember = remember;
        this.memory = memory;
    }

    /**
     * @param userId the signed-in student, from the token
     * @param conversationId a conversation the caller has already been shown to own
     * @param state what the conversation carried into this turn
     * @param question the student's message, stripped
     */
    public Reply run(long userId, long conversationId, ConversationState state, String question) {
        return run(userId, conversationId, state, question, TurnListener.NONE);
    }

    /** As above, telling {@code listener} each step and the answer as it is written (item B4). */
    public Reply run(long userId, long conversationId, ConversationState state, String question,
            TurnListener listener) {
        return guard.forStudent(userId, () -> {
            List<Message> history = messages.findByConversationIdOrderByIdAsc(conversationId);
            listener.status(TurnListener.Step.UNDERSTANDING);
            TurnContext turn = understand(userId, conversationId, memoryContext.choose(userId, state), question, history,
                    listener);
            Reply reply = decide(turn);
            Map<String, Object> notes = new java.util.LinkedHashMap<>();
            notes.put("intent", turn.detection().intent().name());
            notes.put("intent_by", turn.detection().by().name().toLowerCase(Locale.ROOT));
            // a tool may have changed the state (the careers it listed); the guidance flow leaves it as the turn found it
            ConversationState next = (reply.state() != null ? reply.state() : turn.state()).after(turn.entities(),
                    turn.detection().intent());
            if (next.focusCareerId() != null) {
                notes.put("focus", next.focusCareerId());
                if (!next.focusCareerId().equals(turn.state().focusCareerId())) {
                    memory.noteCareer(userId, MemoryStore.Topic.LOOKED_AT, next.focusCareerId());
                }
            }
            // a tool that offers its own buttons (or none) has chosen them; otherwise the rules of item A2 do
            if (!reply.meta().containsKey("actions")) {
                List<NextStep> steps = NextSteps.choose(turn.detection().intent(), next.focusCareerId(),
                        next.focusCareerId() == null ? null : turn.careerTitles().get(next.focusCareerId()),
                        MoreRequest.canFollow(reply.grounding(), reply.meta()));
                if (!steps.isEmpty()) {
                    notes.put("actions", steps.stream().map(NextStep::toMap).toList());
                }
            }
            return reply.withMeta(notes).withState(next);
        });
    }

    /**
     * The conversation's next message after the interest check ended (Decision 83(d)): the exploration goes on with its first question.
     * No model is called and nothing of the student's is read, so this runs outside the generation guard.
     *
     * @param done the student finished the check and its result is stored; otherwise they pressed Not now
     * @throws InterestCheckNotWaitingException when the conversation is not at the triage of an exploration
     */
    public Reply afterInterestCheck(long userId, ConversationState state, boolean done) {
        return flows.afterInterestCheck(state, userId, done);
    }

    /** The first message of a conversation started in a flow (items G1, G2, G4), with the state it starts in. */
    public Reply opening(String flow, long userId, Long cvReviewId) {
        return flows.opening(flow, userId, cvReviewId);
    }

    /**
     * The first message of a practice interview for an active career (item G3), with the state it starts in: fixed text, no model
     * call.
     *
     * @throws InterviewRefusedException for no career, an unknown one or a retired one (FR-06's exception)
     */
    public Reply interviewOpening(String careerId, String exampleKind) {
        return flows.interviewOpening(careerId, exampleKind);
    }

    /**
     * "Tell me more" (item X2; Decision 66(g)): the student pressed the button, so there is no intent vote, no embedding
     * and no retrieval. The answer extends the conversation's latest answer, which must have been built from passages and
     * must not itself be a "Tell me more" answer; otherwise nothing is generated. The conversation's state is left as it was.
     *
     * @throws MoreNotAvailableException if the latest message is not an answer the button may follow
     */
    public Reply runMore(long userId, long conversationId, ConversationState state, TurnListener listener) {
        return guard.forStudent(userId, () -> {
            List<Message> history = messages.findByConversationIdOrderByIdAsc(conversationId);
            if (!MoreRequest.canFollow(history)) {
                throw new MoreNotAvailableException();
            }
            if (student.enabled()) {
                listener.status(TurnListener.Step.READING_PROFILE);
            }
            PromptBuilder.Stable stable = new PromptBuilder.Stable(student.blockFor(userId),
                    memoryContext.blockFor(userId, state), summaries.forPrompt(userId, conversationId, history));
            Reply reply = guidance.more(userId, history, stable, listener);
            if (reply == null) {
                return fixed.cannotAddMore();
            }
            Map<String, Object> notes = new java.util.LinkedHashMap<>();
            String focus = state.focusCareerId();
            if (focus != null) {
                notes.put("focus", focus);
            }
            List<NextStep> steps = NextSteps.choose(Intent.ASK, focus,
                    focus == null ? null : vocabulary.current().titles().get(focus), false);
            if (!steps.isEmpty()) {
                notes.put("actions", steps.stream().map(NextStep::toMap).toList());
            }
            return reply.withMeta(notes);
        });
    }

    /**
     * "Show me a stronger version" (Decision 83(e), (g)(8)): the student pressed the button under the guidance of a practice interview
     * answer. There is no intent vote, no embedding and no retrieval; the one model call rewrites the student's own answer, and the
     * conversation's state is left as it was. Runs inside the generation guard like every model call.
     *
     * @throws RewriteNotAvailableException if the latest message is not guidance a stronger version can follow
     */
    public Reply runRewrite(long userId, long conversationId, TurnListener listener) {
        return guard.forStudent(userId, () -> {
            List<Message> history = messages.findByConversationIdOrderByIdAsc(conversationId);
            if (!flows.canRewrite(history)) {
                throw new RewriteNotAvailableException();
            }
            if (student.enabled()) {
                listener.status(TurnListener.Step.READING_PROFILE);
            }
            return flows.stronger(userId, conversationId, history, student.blockFor(userId), listener);
        });
    }

    /**
     * Stage 1, with no model call: what the message names, then the message embedded once for retrieval and for
     * intent. A message that names no career, in a conversation about one, is also searched with that career's title in
     * front of it (item U3), so "What should I study for it?" finds the career's own passages. All the searches are
     * embedded in a single call.
     */
    private TurnContext understand(long userId, long conversationId, ConversationState state, String question,
            List<Message> history, TurnListener listener) {
        EntityVocabulary.Snapshot names = vocabulary.current();
        Entities entities = settings.entities().enabled() ? names.linker().link(question, state.listedCareerIds())
                : Entities.NONE;
        List<String> texts = new ArrayList<>();
        texts.add(question);
        String previous = TurnContext.previousQuestion(history);
        if (previous != null) {
            texts.add(RetrievalService.joined(previous, question));
        }
        String about = careerAbout(entities, state);
        if (about != null && names.titles().containsKey(about)) {
            texts.add(names.titles().get(about) + " " + question);
        }
        List<float[]> vectors = embeddings.embed(texts);
        Detection detection = router.detect(question, vectors.get(0));
        if (student.enabled()) {
            listener.status(TurnListener.Step.READING_PROFILE);
        }
        return new TurnContext(userId, conversationId, question, history, state, vectors, detection, entities,
                student.blockFor(userId), names.titles(), listener, memoryContext.blockFor(userId, state),
                summaries.forPrompt(userId, conversationId, history));
    }

    /** The career a message with no career named in words is about: the one it points to, else the one in focus. */
    private static String careerAbout(Entities entities, ConversationState state) {
        if (entities.namesCareer()) {
            return null;
        }
        if (!entities.ordinalCareerIds().isEmpty()) {
            return entities.ordinalCareerIds().get(0);
        }
        return state.focusCareerId();
    }

    /** Stage 2: a fixed reply where the rules say so, otherwise a tool where the intent calls for one, otherwise the guidance flow. */
    private Reply decide(TurnContext turn) {
        // Distress is answered by the fixed message whether a keyword rule or the vote found it: a kind reply sent to a
        // message that was not distress costs little; the model answering a distressed student as a question could cost a lot.
        if (turn.detection().intent() == Intent.DISTRESS) {
            return fixed.distress();
        }
        Flow active = flows.active(turn.state());
        // A flow can give a message back (the exploration's triage ends with "Or tell me in your own words"): the conversation then
        // leaves the flow, never having finished it, and the message is routed as any other would be.
        if (active != null && active.declines(turn)) {
            TurnContext left = turn.withState(turn.state().abandonFlow());
            Reply routed = decideOutsideFlows(left);
            return routed.state() == null ? routed.withState(left.state()) : routed;
        }
        return decideWith(turn, active);
    }

    private Reply decideOutsideFlows(TurnContext turn) {
        return decideWith(turn, null);
    }

    private Reply decideWith(TurnContext turn, Flow active) {
        if (turn.detection().intent() == Intent.PAY_DEMAND && turn.detection().by() == Detection.Source.RULE
                && (active == null || !active.ownsPayWords())) {
            return fixed.payAndDemand();
        }
        // "remember that ..." is offered back for a click, with no model call; a flow keeps its step for the next message
        Reply remembered = remember.offer(turn.userId(), turn.question(), turn.state());
        if (remembered != null) {
            return remembered;
        }
        // a conversation in a flow gives the flow its messages until the flow leaves; a message can also call a flow in
        if (active != null) {
            return active.handle(turn);
        }
        if (AssistantFlows.wouldRestartEnded(turn.detection(), turn.state())) {
            return tools.whatNext(turn);
        }
        Reply entered = flows.enteredBy(turn.detection().intent(), turn.state());
        if (entered != null) {
            return entered;
        }
        return tools.handle(turn, () -> {
            turn.listener().status(TurnListener.Step.SEARCHING);
            return guidance.handle(turn);
        });
    }
}
