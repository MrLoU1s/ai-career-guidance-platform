package com.careerguidance.backend.assistant;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.RetrievalService;

/**
 * Runs one turn of the assistant (design record 3.1): understand, decide, act, answer. Today understanding is the
 * intent (item U1), the decision is a fixed reply for pay and demand (item T5) or the guidance flow, and the flow acts
 * and answers. Entities, conversation state and tools join these stages with items U2, U3 and A1. One assistant with
 * flows and server-side tools, which is not multi-agent.
 *
 * <p>The turn runs inside the generation guard (NFR-11): one in flight per student, a small bounded queue, a fast
 * refusal when full. The conversation's history is read inside it, so a turn sees every answer before it.
 */
@Service
public class AssistantEngine {

    private final GenerationGuard guard;
    private final MessageRepository messages;
    private final EmbeddingClient embeddings;
    private final IntentRouter router;
    private final FixedReplies fixed;
    private final Flow guidance;

    public AssistantEngine(GenerationGuard guard, MessageRepository messages, EmbeddingClient embeddings,
            IntentRouter router, FixedReplies fixed, GuidanceFlow guidance) {
        this.guard = guard;
        this.messages = messages;
        this.embeddings = embeddings;
        this.router = router;
        this.fixed = fixed;
        this.guidance = guidance;
    }

    /**
     * @param userId the signed-in student, from the token
     * @param conversationId a conversation the caller has already been shown to own
     * @param question the student's message, stripped
     */
    public Reply run(long userId, long conversationId, String question) {
        return guard.forStudent(userId, () -> {
            List<Message> history = messages.findByConversationIdOrderByIdAsc(conversationId);
            TurnContext turn = understand(userId, conversationId, question, history);
            Reply reply = decide(turn);
            return reply.withMeta(Map.of("intent", turn.detection().intent().name(),
                    "intent_by", turn.detection().by().name().toLowerCase(Locale.ROOT)));
        });
    }

    /** Stage 1: the message embedded once, for retrieval and for intent. No model call. */
    private TurnContext understand(long userId, long conversationId, String question, List<Message> history) {
        String previous = TurnContext.previousQuestion(history);
        List<float[]> vectors = embeddings.embed(previous == null ? List.of(question)
                : List.of(question, RetrievalService.joined(previous, question)));
        return new TurnContext(userId, conversationId, question, history, vectors,
                router.detect(question, vectors.get(0)));
    }

    /** Stage 2: a fixed reply where the rules say so, otherwise the guidance flow. */
    private Reply decide(TurnContext turn) {
        if (turn.detection().intent() == Intent.PAY_DEMAND && turn.detection().by() == Detection.Source.RULE) {
            return fixed.payAndDemand();
        }
        return guidance.handle(turn);
    }
}
