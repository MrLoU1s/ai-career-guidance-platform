package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

/**
 * FR-03 / UC-03: a student's career question answered from the knowledge base, recorded as messages of the
 * current conversation (Figure 4.4). No memory carries between conversations (Decision 21).
 *
 * <p>Nothing about the question or the answer is logged: they are stored, by design, only in the messages
 * table with their grounding record.
 */
@Service
public class ConversationService {

    private static final Logger log = LoggerFactory.getLogger(ConversationService.class);

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final RetrievalService retrieval;
    private final NotCoveredReply notCovered;
    private final DocumentRegister register;
    private final PromptBuilder prompts;
    private final GenerationClient generation;
    private final GenerationGuard guard;
    private final TransactionTemplate tx;

    public ConversationService(ConversationRepository conversations, MessageRepository messages,
            RetrievalService retrieval, NotCoveredReply notCovered, DocumentRegister register, PromptBuilder prompts,
            GenerationClient generation, GenerationGuard guard, TransactionTemplate tx) {
        this.conversations = conversations;
        this.messages = messages;
        this.retrieval = retrieval;
        this.notCovered = notCovered;
        this.register = register;
        this.prompts = prompts;
        this.generation = generation;
        this.guard = guard;
        this.tx = tx;
    }

    public ConversationView start(long userId) {
        return ConversationView.of(conversations.save(new Conversation(userId, Instant.now())), null);
    }

    public List<ConversationView> list(long userId) {
        List<Conversation> found = conversations.findByUserIdOrderByStartedAtDescIdDesc(userId);
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, String> titles = messages
                .firstBySender(found.stream().map(Conversation::getId).toList(), Message.Sender.STUDENT).stream()
                .collect(Collectors.toMap(Message::getConversationId, m -> ConversationTitle.of(m.getContent())));
        return found.stream().map(c -> ConversationView.of(c, titles.get(c.getId()))).toList();
    }

    /** Only the caller's own question is described (Decision 53, D5); nothing about any other student. */
    public AnswerStatusView answerStatus(long userId) {
        return new AnswerStatusView(guard.stateOf(userId).name());
    }

    public List<MessageView> messages(long userId, long conversationId) {
        Conversation conversation = owned(userId, conversationId);
        return messages.findByConversationIdOrderByIdAsc(conversation.getId()).stream()
                .map(m -> MessageView.of(m, register)).toList();
    }

    /**
     * Retrieve; if nothing clears the threshold, the fixed not-covered reply with an empty grounding record and no
     * model call (G-e point 2); otherwise the grounded prompt, the model, the sanity check, and the answer with its
     * grounding record. On any failure nothing is stored and nothing is retried (G-e point 6).
     */
    public MessageView ask(long userId, long conversationId, String question) {
        Conversation conversation = owned(userId, conversationId);
        String asked = question.strip();
        Instant askedAt = Instant.now();
        return guard.forStudent(userId, () -> {
            List<Message> history = messages.findByConversationIdOrderByIdAsc(conversation.getId());
            Retrieval found = retrieval.retrieve(asked, previousQuestion(history));
            if (!found.covered()) {
                log.info("Question not covered: no passage cleared the threshold; no model call made");
                return store(conversation, asked, askedAt, notCovered.text(), new Grounding(found.kbVersion(), List.of()));
            }
            long started = System.nanoTime();
            Generation generated = guard.generate(userId,
                    () -> generation.generate(prompts.build(asked, found.passages(), history)));
            String answer = AnswerCheck.accept(generated);
            log.info("Answer generated in {} ms: {} prompt tokens, {} generated, stop reason {}, {} passages",
                    (System.nanoTime() - started) / 1_000_000, generated.promptTokens(), generated.generatedTokens(),
                    generated.doneReason(), found.passages().size());
            return store(conversation, asked, askedAt, answer, Grounding.of(found));
        });
    }

    private MessageView store(Conversation conversation, String question, Instant askedAt, String answer,
            Grounding grounding) {
        return tx.execute(status -> {
            messages.save(Message.fromStudent(conversation.getId(), question, askedAt));
            Message reply = messages.save(Message.fromAssistant(conversation.getId(), answer, grounding, Instant.now()));
            return MessageView.of(reply, register);
        });
    }

    private Conversation owned(long userId, long conversationId) {
        return conversations.findByIdAndUserId(conversationId, userId).orElseThrow(ConversationNotFoundException::new);
    }

    private static String previousQuestion(List<Message> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).getSender() == Message.Sender.STUDENT) {
                return history.get(i).getContent();
            }
        }
        return null;
    }
}
