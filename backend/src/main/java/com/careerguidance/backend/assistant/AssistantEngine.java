package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.conversation.RewriteNotAvailableException;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * Runs one turn of the assistant (v2 plan 6.5; Decision 92). One assistant, not several agents:
 * <ol>
 * <li>the screen ({@link InputScreen}), with no model call: a student in distress gets the fixed crisis reply;</li>
 * <li>a conversation in a flow (onboarding, exploration, a conversation about a CV review, interview practice) gives the flow its
 *     message, until Sprints 4 and 5 rebuild them;</li>
 * <li>"remember that ..." is offered back for a click, with no model call (a rule for a write, which the plan keeps);</li>
 * <li>everything else is the guidance turn ({@link AssistantTurn}), where the model chooses its tools.</li>
 * </ol>
 * The turn runs inside the generation guard (NFR-11): one in flight per student, a bounded number of model calls across the
 * platform, a fast refusal when full. The conversation's history is read inside it, so a turn sees every answer before it.
 *
 * <p>Memory (items M1 and M3; Decision 80): at a conversation's first turn with memory on, the notes its prompt will carry are
 * chosen and recorded in its state. A career a tool reads takes the focus and is remembered for later conversations.
 */
@Service
public class AssistantEngine {

    private final GenerationGuard guard;
    private final MessageRepository messages;
    private final EmbeddingClient embeddings;
    private final StudentContext student;
    private final InputScreen screen;
    private final FixedReplies fixed;
    private final AssistantTurn turn;
    private final AssistantFlows flows;
    private final MemoryContext memoryContext;
    private final RollingSummary summaries;
    private final RememberRule remember;
    private final MemoryStore memory;

    public AssistantEngine(GenerationGuard guard, MessageRepository messages, EmbeddingClient embeddings, StudentContext student,
            InputScreen screen, FixedReplies fixed, AssistantTurn turn, AssistantFlows flows, MemoryContext memoryContext,
            RollingSummary summaries, RememberRule remember, MemoryStore memory) {
        this.guard = guard;
        this.messages = messages;
        this.embeddings = embeddings;
        this.student = student;
        this.screen = screen;
        this.fixed = fixed;
        this.turn = turn;
        this.flows = flows;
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
    public Reply run(long userId, long conversationId, ConversationState state, String question, TurnListener listener) {
        return guard.forStudent(userId, () -> {
            List<Message> history = messages.findByConversationIdOrderByIdAsc(conversationId);
            ConversationState chosen = memoryContext.choose(userId, conversationId, state, question);
            InputScreen.Screened screened = screen.screen(question);
            Reply reply = decide(userId, conversationId, chosen, question, history, screened, listener);
            ConversationState next = reply.state() != null ? reply.state() : chosen;
            Map<String, Object> notes = new LinkedHashMap<>();
            if (next.focusCareerId() != null) {
                notes.put("focus", next.focusCareerId());
                if (!Objects.equals(next.focusCareerId(), chosen.focusCareerId())) {
                    memory.noteCareer(userId, MemoryStore.Topic.LOOKED_AT, next.focusCareerId(), "conversation:" + conversationId);
                }
            }
            if (!reply.meta().containsKey("actions")) {
                notes.put("actions", List.of());
            }
            return reply.withMeta(notes).withState(next);
        });
    }

    private Reply decide(long userId, long conversationId, ConversationState state, String question, List<Message> history,
            InputScreen.Screened screened, TurnListener listener) {
        // Distress is answered by the fixed message: a kind reply sent to a message that was not distress costs little; the model
        // answering a distressed student as a question could cost a lot (item T4; v2 plan M-K4)
        if (screened.distress()) {
            return fixed.distress().withMeta(Map.of("screen", "distress", "actions", List.of()));
        }
        ConversationState current = state;
        Flow active = flows.active(current);
        if (active != null) {
            listener.status(TurnListener.Step.UNDERSTANDING);
            TurnContext context = flowTurn(userId, conversationId, current, question, history, listener);
            // A flow can give a message back (the exploration's triage ends with "Or tell me in your own words"): the conversation then
            // leaves the flow, never having finished it, and the message is a guidance turn like any other
            if (!active.declines(context)) {
                String lead = active.lead(current, question);
                if (lead != null) {
                    // Decision 95(f): the model leads this step, as a guidance turn with the flow's instructions added
                    Reply remembered = remember.offer(userId, question, current);
                    if (remembered != null) {
                        return remembered.state() == null ? remembered.withState(current) : remembered;
                    }
                    // a flow that owns the pay words ("a steady income") is not asking about pay
                    InputScreen.Screened asked = active.ownsPayWords()
                            ? new InputScreen.Screened(false, false, screened.tripwires()) : screened;
                    Reply answered = turn.run(userId, conversationId, current, question, history, asked, listener, lead);
                    return active.afterLed(answered.state() == null ? answered.withState(current) : answered);
                }
                if (screened.pay() && !active.ownsPayWords()) {
                    return fixed.payAndDemand();
                }
                Reply remembered = remember.offer(userId, question, current);
                return remembered != null ? remembered : active.handle(context);
            }
            current = current.abandonFlow();
        }
        Reply remembered = remember.offer(userId, question, current);
        if (remembered != null) {
            return remembered.state() == null ? remembered.withState(current) : remembered;
        }
        Reply answered = turn.run(userId, conversationId, current, question, history, screened, listener);
        return answered.state() == null ? answered.withState(current) : answered;
    }

    /** What a flow's turn may use: the message embedded once, and the blocks its prompt carries. */
    private TurnContext flowTurn(long userId, long conversationId, ConversationState state, String question, List<Message> history,
            TurnListener listener) {
        List<float[]> vectors = embeddings.embed(List.of(question));
        if (student.enabled()) {
            listener.status(TurnListener.Step.READING_PROFILE);
        }
        return new TurnContext(userId, conversationId, question, history, state, vectors, student.blockFor(userId), listener,
                memoryContext.blockFor(userId, state), summaries.forPrompt(userId, conversationId, history));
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
    public Reply opening(String flow, long userId, Long coachingRunId) {
        return flows.opening(flow, userId, coachingRunId);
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
     * "Show me a stronger version" (Decision 83(e), (g)(8)): the student pressed the button under the guidance of a practice interview
     * answer. The one model call rewrites the student's own answer, and the conversation's state is left as it was. Runs inside the
     * generation guard like every model call.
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
}
