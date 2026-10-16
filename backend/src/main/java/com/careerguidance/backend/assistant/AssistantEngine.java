package com.careerguidance.backend.assistant;

import org.springframework.stereotype.Service;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.MessageRepository;

/**
 * Runs one turn of the assistant (design record 3.1). Today it chooses the guidance flow for every turn; the stages in
 * front of it (understand, decide) arrive with items U1 to U4, and they pick the flow and the tools. One assistant
 * with flows and server-side tools, which is not multi-agent.
 *
 * <p>The turn runs inside the generation guard (NFR-11): one in flight per student, a small bounded queue, a fast
 * refusal when full. The conversation's history is read inside it, so a turn sees every answer before it.
 */
@Service
public class AssistantEngine {

    private final GenerationGuard guard;
    private final MessageRepository messages;
    private final Flow guidance;

    public AssistantEngine(GenerationGuard guard, MessageRepository messages, GuidanceFlow guidance) {
        this.guard = guard;
        this.messages = messages;
        this.guidance = guidance;
    }

    /**
     * @param userId the signed-in student, from the token
     * @param conversationId a conversation the caller has already been shown to own
     * @param question the student's message, stripped
     */
    public Reply run(long userId, long conversationId, String question) {
        return guard.forStudent(userId, () -> {
            TurnContext turn = new TurnContext(userId, conversationId, question,
                    messages.findByConversationIdOrderByIdAsc(conversationId));
            return guidance.handle(turn);
        });
    }
}
