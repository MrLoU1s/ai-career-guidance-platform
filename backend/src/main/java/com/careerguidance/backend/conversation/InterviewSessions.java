package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.AssistantEngine;
import com.careerguidance.backend.assistant.AssistantProperties;
import com.careerguidance.backend.assistant.Reply;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * Practice-interview sessions (item G3; FR-06; UC-06): conversations of kind {@code INTERVIEW}, each for one active career. A
 * session starts with the assistant's fixed opening and first question, stored at once with no model call; the student's answers
 * and the assistant's guidance are then asked and read through the ordinary conversation calls, so the stored turns, the grounding
 * record, FR-10's deletion and the one-answer-at-a-time guard all come with it. This service owns what is specific to a session:
 * starting one for a chosen career, listing the student's sessions, and describing one.
 *
 * <p>Every call acts for the token's student only: another student's session is a 404, exactly as another student's conversation is.
 */
@Service
public class InterviewSessions {

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final AssistantEngine assistant;
    private final AssistantProperties settings;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final MemoryStore memory;

    public InterviewSessions(ConversationRepository conversations, MessageRepository messages, AssistantEngine assistant,
            AssistantProperties settings, JdbcTemplate jdbc, TransactionTemplate tx, MemoryStore memory) {
        this.conversations = conversations;
        this.messages = messages;
        this.assistant = assistant;
        this.settings = settings;
        this.jdbc = jdbc;
        this.tx = tx;
        this.memory = memory;
    }

    /**
     * Starts a session for an active career. No career, an unknown one or a retired one means no session, and nothing is stored.
     *
     * @throws com.careerguidance.backend.assistant.InterviewRefusedException when the career cannot be chosen
     */
    public InterviewView start(long userId, String careerId, String exampleKind) {
        Reply opening = assistant.interviewOpening(careerId, exampleKind);
        InterviewView started = tx.execute(status -> {
            Conversation conversation = Conversation.interview(userId, careerId, Instant.now());
            conversation.changeState(opening.state().toMap());
            Conversation saved = conversations.save(conversation);
            messages.save(Message.fromAssistant(saved.getId(), opening.text(), opening.grounding(), opening.meta(), Instant.now()));
            return describe(saved, titleOf(careerId));
        });
        // remembered for later conversations, when the student's memory is on (item M3)
        memory.noteCareer(userId, MemoryStore.Topic.INTERVIEW_PRACTISED, opening.state().focusCareerId(),
                "interview:" + started.conversationId());
        return started;
    }

    /** The caller's sessions, newest first. A session of a career that has since been retired is still listed. */
    public List<InterviewView> list(long userId) {
        List<Conversation> found = conversations.findByUserIdAndKindOrderByStartedAtDescIdDesc(userId, Conversation.Kind.INTERVIEW);
        Map<String, String> titles = titles();
        return found.stream().map(c -> describe(c, titles.getOrDefault(c.getCareerId(), c.getCareerId()))).toList();
    }

    /** @throws ConversationNotFoundException unless the session is an interview and the caller's own */
    public InterviewView get(long userId, long conversationId) {
        Conversation found = conversations.findByIdAndUserId(conversationId, userId)
                .filter(c -> c.getKind() == Conversation.Kind.INTERVIEW).orElseThrow(ConversationNotFoundException::new);
        return describe(found, titleOf(found.getCareerId()));
    }

    private InterviewView describe(Conversation conversation, String title) {
        List<Message> history = messages.findByConversationIdOrderByIdAsc(conversation.getId());
        boolean finished = "DONE".equals(conversation.getState().get("step"));
        return new InterviewView(conversation.getId(), conversation.getStartedAt(), conversation.getCareerId(), title,
                settings.interview().questions(), InterviewPrompt.ordinal(history, history.size() - 1), finished,
                settings.interview().maxAnswerChars());
    }

    private String titleOf(String careerId) {
        return titles().getOrDefault(careerId, careerId);
    }

    private Map<String, String> titles() {
        Map<String, String> titles = new java.util.HashMap<>();
        jdbc.query("SELECT career_id, title FROM career_records", rs -> {
            titles.put(rs.getString("career_id"), rs.getString("title"));
        });
        return titles;
    }
}
