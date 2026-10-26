package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.AssistantEngine;
import com.careerguidance.backend.assistant.ConversationState;
import com.careerguidance.backend.assistant.MemoryExtraction;
import com.careerguidance.backend.assistant.Reply;
import com.careerguidance.backend.assistant.TurnListener;
import com.careerguidance.backend.knowledge.DocumentRegister;

/**
 * FR-03 / UC-03: a student's conversations and the messages recorded in them (Figure 4.4). The turn itself, from
 * question to answer, is the assistant's (Decision 64); this service owns the storage around it.
 *
 * <p>Nothing about the question or the answer is logged: they are stored, by design, only in the messages
 * table with their grounding record.
 */
@Service
public class ConversationService {

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final DocumentRegister register;
    private final AssistantEngine assistant;
    private final GenerationGuard guard;
    private final TransactionTemplate tx;
    private final MemoryExtraction extraction;
    private final GapLog gaps;

    public ConversationService(ConversationRepository conversations, MessageRepository messages,
            DocumentRegister register, AssistantEngine assistant, GenerationGuard guard, TransactionTemplate tx,
            MemoryExtraction extraction, GapLog gaps) {
        this.conversations = conversations;
        this.messages = messages;
        this.register = register;
        this.assistant = assistant;
        this.guard = guard;
        this.tx = tx;
        this.extraction = extraction;
        this.gaps = gaps;
    }

    /** The words stored for the student's press of "Show me a stronger version": the server's own, whatever the client sent. */
    static final String REWRITE_QUESTION = "Show me a stronger version";

    /** A new conversation; the student's previous one is now finished, so its notes may be proposed in idle time (item M2). */
    public ConversationView start(long userId) {
        Conversation saved = conversations.save(new Conversation(userId, Instant.now()));
        extraction.afterNewConversation(userId, saved.getId());
        return ConversationView.of(saved, null);
    }

    /**
     * A conversation that begins in a flow (items G1, G2, G4): it is created in the flow's state and holds the assistant's
     * opening message, which the screen shows at once. With no flow it is plain guidance, as before.
     *
     * @throws ConversationNotFoundException for a review that is not the caller's own
     */
    public ConversationView start(long userId, StartRequest request) {
        if (request == null || request.flow() == null) {
            return start(userId);
        }
        Reply opening = assistant.opening(request.flow(), userId, request.cvReviewId());
        ConversationView started = tx.execute(status -> {
            Conversation conversation = new Conversation(userId, Instant.now());
            conversation.changeState(opening.state().toMap());
            Conversation saved = conversations.save(conversation);
            messages.save(Message.fromAssistant(saved.getId(), opening.text(), opening.grounding(), opening.meta(), Instant.now()));
            return ConversationView.of(saved, null);
        });
        extraction.afterNewConversation(userId, started.conversationId());
        return started;
    }

    /**
     * The student came back from the interest check, finished or declined (Decision 83(d)): the exploration they opened it from goes on
     * with its first question, stored as the conversation's next message, with no message of the student's and no model call.
     *
     * @param done the check was finished and its result stored; otherwise the student pressed Not now
     * @throws com.careerguidance.backend.assistant.InterestCheckNotWaitingException when the conversation is not at the triage of an
     *         exploration (it is the caller's own, or the call is a 404 first)
     */
    public MessageView afterInterestCheck(long userId, long conversationId, boolean done) {
        Conversation conversation = owned(userId, conversationId);
        Reply reply = assistant.afterInterestCheck(userId, ConversationState.from(conversation.getState()), done);
        return tx.execute(status -> {
            Message stored = messages.save(Message.fromAssistant(conversation.getId(), reply.text(), reply.grounding(), reply.meta(),
                    Instant.now()));
            conversations.findById(conversation.getId()).ifPresent(c -> c.changeState(reply.state().toMap()));
            return MessageView.of(stored, register);
        });
    }

    public List<ConversationView> list(long userId) {
        // Guidance only: an interview session is read on its own screen (item G3)
        List<Conversation> found = conversations.findByUserIdAndKindOrderByStartedAtDescIdDesc(userId, Conversation.Kind.GUIDANCE);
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
     * The assistant answers: its engine runs the turn inside the generation guard (a not-covered question makes no
     * model call, G-e point 2), and the question and the reply are stored together afterwards. On any failure nothing
     * is stored and nothing is retried (G-e point 6).
     */
    public MessageView ask(long userId, long conversationId, String question) {
        return ask(userId, conversationId, question, TurnListener.NONE);
    }

    /** As above, telling {@code listener} each step and the answer as it is written (item B4). */
    public MessageView ask(long userId, long conversationId, String question, TurnListener listener) {
        return ask(userId, conversationId, question, false, listener);
    }

    /**
     * @param more the student pressed "Tell me more" (item X2), which version 2 replaced with follow-up questions (plan M-11): it is
     *        refused, as it always was where it was not offered
     */
    public MessageView ask(long userId, long conversationId, String question, boolean more, TurnListener listener) {
        return ask(userId, conversationId, question, more, false, listener);
    }

    /**
     * @param rewrite the student pressed "Show me a stronger version" under the guidance of a practice interview answer (Decision
     *        83(e)): the message stored is the button's fixed words, with the request the model was sent, and the reply is the rewrite
     *        of the student's latest answer
     */
    public MessageView ask(long userId, long conversationId, String question, boolean more, boolean rewrite, TurnListener listener) {
        Conversation conversation = owned(userId, conversationId);
        Instant askedAt = Instant.now();
        ConversationState state = ConversationState.from(conversation.getState());
        if (rewrite) {
            // only a practice interview has one; its message is the button's words and holds the request, which a later prompt shows
            // again exactly as it was sent
            if (conversation.getKind() != Conversation.Kind.INTERVIEW) {
                throw new RewriteNotAvailableException();
            }
            Reply reply = assistant.runRewrite(userId, conversation.getId(), listener);
            Map<String, Object> replyMeta = new java.util.LinkedHashMap<>(reply.meta());
            Object request = replyMeta.remove(com.careerguidance.backend.conversation.InterviewPrompt.REWRITE_REQUEST);
            Map<String, Object> askedMeta = new java.util.LinkedHashMap<>();
            askedMeta.put(com.careerguidance.backend.conversation.InterviewPrompt.REWRITE, true);
            askedMeta.put(com.careerguidance.backend.conversation.InterviewPrompt.REWRITE_REQUEST, request);
            return store(conversation, REWRITE_QUESTION, askedMeta, askedAt,
                    new Reply(reply.text(), reply.grounding(), replyMeta, reply.state()));
        }
        if (more) {
            throw new MoreNotAvailableException();
        }
        String asked = question.strip();
        Reply reply = assistant.run(userId, conversation.getId(), state, asked, listener);
        return store(conversation, asked, null, askedAt, reply);
    }

    private MessageView store(Conversation conversation, String question, Map<String, Object> questionMeta,
            Instant askedAt, Reply reply) {
        MessageView view = tx.execute(status -> {
            messages.save(Message.fromStudent(conversation.getId(), question, questionMeta, askedAt));
            Message stored = messages.save(Message.fromAssistant(conversation.getId(), reply.text(), reply.grounding(),
                    reply.meta(), reply.trace(), Instant.now()));
            if (reply.state() != null) {
                conversations.findById(conversation.getId()).ifPresent(c -> c.changeState(reply.state().toMap()));
            }
            if (Boolean.FALSE.equals(reply.meta().get("covered"))) {
                // item X3: a question the knowledge base did not cover, counted by the nearest category and nothing else
                gaps.add(GapLog.Kind.NOT_COVERED, reply.meta().get("nearest_category") instanceof String category ? category : GapLog.NONE,
                        reply.grounding() == null ? null : reply.grounding().kbVersion());
            }
            countWebSources(reply);
            return MessageView.of(stored, register);
        });
        return view;
    }

    /**
     * The web tier (v2 plan 6.6, "memory could add them"): each web page the answer cites adds one to the gap log under the nearest
     * knowledge-base category, by its public address, with no user and no text. An answer that searched the web and cited no page
     * is counted once with no address.
     */
    private void countWebSources(Reply reply) {
        Grounding grounding = reply.grounding();
        if (grounding == null || grounding.web().isEmpty()) {
            return;
        }
        String topic = reply.meta().get("nearest_category") instanceof String category ? category : GapLog.NONE;
        List<?> cited = reply.meta().get("web_citations") instanceof List<?> numbers ? numbers : List.of();
        if (cited.isEmpty()) {
            gaps.addWebSource(topic, grounding.kbVersion(), "");
            return;
        }
        for (Object number : cited) {
            grounding.web().stream().filter(source -> number instanceof Number n && source.number() == n.intValue()).findFirst()
                    .ifPresent(source -> gaps.addWebSource(topic, grounding.kbVersion(), source.url()));
        }
    }

    /**
     * The student's "helpful" or "not helpful" on one answer of their own conversation (item X3); {@code null} takes the vote back.
     * Only an answer built from passages or from the platform's data can be rated. A first "not helpful" adds one to the gap log
     * under the category of the document the answer leaned on first; changing it back takes that one off. The log keeps no user and
     * no text.
     *
     * @throws ConversationNotFoundException the conversation is not the caller's
     * @throws FeedbackNotAvailableException the message is not an answer of this conversation that can be rated
     */
    public Boolean rate(long userId, long conversationId, long messageId, Boolean helpful) {
        owned(userId, conversationId);
        return tx.execute(status -> {
            Message message = messages.findById(messageId)
                    .filter(m -> m.getConversationId().equals(conversationId) && m.getSender() == Message.Sender.ASSISTANT)
                    .orElseThrow(FeedbackNotAvailableException::new);
            Grounding grounding = message.getGrounding();
            if (grounding == null || (grounding.passages().isEmpty() && grounding.tools().isEmpty() && grounding.web().isEmpty())) {
                throw new FeedbackNotAvailableException();
            }
            Boolean before = message.getHelpful();
            message.rate(helpful);
            String topic = topicOf(grounding);
            if (Boolean.FALSE.equals(helpful) && !Boolean.FALSE.equals(before)) {
                gaps.add(GapLog.Kind.UNHELPFUL, topic, grounding.kbVersion());
            } else if (Boolean.FALSE.equals(before) && !Boolean.FALSE.equals(helpful)) {
                gaps.remove(GapLog.Kind.UNHELPFUL, topic, grounding.kbVersion());
            }
            return helpful;
        });
    }

    /** The category of the first document an answer was built from, else the tool that built it, else "none". */
    private String topicOf(Grounding grounding) {
        if (!grounding.documents().isEmpty()) {
            String category = register.category(grounding.documents().get(0));
            return category == null ? GapLog.NONE : category;
        }
        return grounding.tools().isEmpty() ? GapLog.NONE : grounding.tools().get(0).tool();
    }

    /** Throws {@link ConversationNotFoundException} unless the conversation is the caller's own. */
    public void requireOwned(long userId, long conversationId) {
        owned(userId, conversationId);
    }

    private Conversation owned(long userId, long conversationId) {
        return conversations.findByIdAndUserId(conversationId, userId).orElseThrow(ConversationNotFoundException::new);
    }
}
