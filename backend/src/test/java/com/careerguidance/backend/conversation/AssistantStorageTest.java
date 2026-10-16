package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.conversation.Conversation.Kind;
import com.careerguidance.backend.conversation.Grounding.ToolUse;

/**
 * The assistant's storage (Decision 64, item B5): what a conversation and a message now carry, read back through the
 * mapping the application uses, and the two rules the database itself keeps (an interview session has a career; only
 * an answer can be rated). That all of it goes with the student is PersonalDataSchemaTest's check.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class AssistantStorageTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ConversationRepository conversations;
    @Autowired
    private MessageRepository messages;

    private long userId;

    @BeforeEach
    void aStudent() {
        userId = jdbc.queryForObject(
                "INSERT INTO users (email, role) VALUES ('assistant.storage@strathmore.edu', 'STUDENT') RETURNING user_id",
                Long.class);
    }

    @AfterEach
    void removeTheStudent() {
        jdbc.update("DELETE FROM users WHERE user_id = ?", userId);
    }

    @Test
    void aNewConversationIsGuidanceWithAnEmptyStateAndNoSummary() {
        Conversation saved = conversations.save(new Conversation(userId, Instant.now()));

        Conversation read = conversations.findById(saved.getId()).orElseThrow();

        assertThat(read.getKind()).isEqualTo(Kind.GUIDANCE);
        assertThat(read.getCareerId()).isNull();
        assertThat(read.getState()).isEmpty();
        assertThat(read.getSummary()).isNull();
    }

    @Test
    void aConversationsStateAndSummaryAreReadBackFromTheDatabase() {
        Conversation saved = conversations.save(new Conversation(userId, Instant.now()));

        jdbc.update("UPDATE conversations SET state = '{\"focus\": \"C001\", \"listed\": [\"C001\", \"C002\"]}'::jsonb, "
                + "summary = 'Asked about actuaries.' WHERE conversation_id = ?", saved.getId());
        Conversation read = conversations.findById(saved.getId()).orElseThrow();

        assertThat(read.getState()).containsEntry("focus", "C001").containsEntry("listed", List.of("C001", "C002"));
        assertThat(read.getSummary()).isEqualTo("Asked about actuaries.");
    }

    @Test
    void anAnswersMetaFeedbackAndToolsAreReadBack() {
        Conversation conversation = conversations.save(new Conversation(userId, Instant.now()));
        Grounding grounding = new Grounding("0.3.3", List.of(),
                List.of(new ToolUse("career-facts", "careers-1", List.of("C001"))));
        Message saved = messages.save(Message.fromAssistant(conversation.getId(), "An answer.", grounding, Instant.now()));

        jdbc.update("UPDATE messages SET meta = '{\"intent\": \"ASK\"}'::jsonb, helpful = TRUE WHERE message_id = ?",
                saved.getId());
        Message read = messages.findById(saved.getId()).orElseThrow();

        assertThat(read.getMeta()).containsEntry("intent", "ASK");
        assertThat(read.getHelpful()).isTrue();
        assertThat(read.getGrounding().tools()).containsExactly(new ToolUse("career-facts", "careers-1", List.of("C001")));
    }

    @Test
    void aGroundingRecordStoredBeforeToolsExistedReadsAsHavingNone() {
        Conversation conversation = conversations.save(new Conversation(userId, Instant.now()));
        long id = jdbc.queryForObject("INSERT INTO messages (conversation_id, sender, content, created_at, grounding) "
                + "VALUES (?, 'ASSISTANT', 'Old answer.', now(), '{\"kb_version\": \"0.3.3\", \"passages\": []}'::jsonb) "
                + "RETURNING message_id", Long.class, conversation.getId());

        Message read = messages.findById(id).orElseThrow();

        assertThat(read.getGrounding().tools()).isEmpty();
        assertThat(read.getMeta()).isNull();
        assertThat(read.getHelpful()).isNull();
    }

    @Test
    void anInterviewSessionWithoutACareerIsRefusedByTheDatabase() {
        Conversation saved = conversations.save(new Conversation(userId, Instant.now()));

        assertThatThrownBy(() -> jdbc.update("UPDATE conversations SET kind = 'INTERVIEW' WHERE conversation_id = ?",
                saved.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE conversations SET kind = 'ESSAY' WHERE conversation_id = ?",
                saved.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aStudentsOwnMessageCannotBeRated() {
        Conversation conversation = conversations.save(new Conversation(userId, Instant.now()));
        Message question = messages.save(Message.fromStudent(conversation.getId(), "A question?", Instant.now()));

        assertThatThrownBy(() -> jdbc.update("UPDATE messages SET helpful = TRUE WHERE message_id = ?", question.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
