package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;

/**
 * Items P1 and P2 against the real database, and the first of the non-negotiable cases of Part 11: what the assistant
 * reads about a student is that student's own and no one else's. Two students with different profiles,
 * recommendations and CV reviews; each block holds its owner's data only.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class StudentContextIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StudentContext context;
    @Autowired
    private StarterQuestions starters;
    @Autowired
    private NextStepSuggestion suggestion;
    @Autowired
    private AssistantToolbox tools;

    private long amara;
    private long brian;
    private long carol;

    @BeforeEach
    void threeStudents() {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        for (int i = 1; i <= 4; i++) {
            jdbc.update("INSERT INTO career_records (career_id, kesco_code, title, description, required_skills, "
                    + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version) "
                    + "VALUES (?, '2512-12', ?, 'd', 's', 'f', 'i', 'r', false, false, 'active', 'test')",
                    "C00" + i, "Career " + i);
        }
        amara = student("amara@strathmore.edu");
        brian = student("brian@strathmore.edu");
        carol = student("carol@strathmore.edu"); // never saved a profile

        profile(amara, "[\"Python\", \"SQL\"]", "[\"data analysis\"]", "BBIT", "[\"avoid-exam\"]");
        recommendation(amara, "C004", "C003"); // an older one, to be ignored
        recommendation(amara, "C001", "C002", "C003", "C004"); // the latest: only its top three count
        coachingRun(amara, "C002");

        profile(brian, "[\"Welding\"]", "[\"ships\"]", "Marine Engineering", "[]");
    }

    @Test
    void aStudentsBlockHoldsTheirProfileTheirLatestTopThreeAndTheirLatestReviewsGaps() {
        String block = context.blockFor(amara);

        assertThat(block).isEqualTo("Programme: BBIT. Skills: Python, SQL. Interests: data analysis. "
                + "Would like to avoid extra professional or licensure exams. "
                + "Last recommended careers: Career 1, Career 2, Career 3. "
                + "Last CV coaching, for Career 2, did not show yet: Mathematics.");
    }

    @Test
    void noStudentsDataReachesAnotherStudentsBlock() {
        String brians = context.blockFor(brian);

        assertThat(brians).isEqualTo("Programme: Marine Engineering. Skills: Welding. Interests: ships.");
        assertThat(brians).doesNotContain("Python").doesNotContain("BBIT").doesNotContain("Career")
                .doesNotContain("Mathematics");
    }

    @Test
    void aStudentWhoHasSharedNothingHasNoBlockEvenWhenOthersHaveData() {
        assertThat(context.blockFor(carol)).isNull();
    }

    @Test
    void theStarterQuestionsAreBuiltFromTheCallersOwnDataOnly() {
        assertThat(starters.forUser(amara)).containsExactly("What does a Career 1 do?",
                "How do I show Python on my CV?", "What skills does a Career 2 need?");
        assertThat(starters.forUser(brian)).containsExactly("How do I show Welding on my CV?",
                "What should I put at the top of my CV?", "How do I prepare for a job interview?");
        assertThat(starters.forUser(carol)).containsExactlyElementsOf(StarterQuestions.GENERAL);
    }

    @Test
    void theDashboardSuggestionIsEachStudentsOwn() {
        assertThat(suggestion.forUser(carol).target()).as("no profile").isEqualTo(NextStep.ONBOARDING);
        assertThat(suggestion.forUser(brian).target()).as("a profile and no recommendations").isEqualTo(NextStep.RECOMMENDATIONS);
        NextStep practise = suggestion.forUser(amara);
        assertThat(practise.target()).as("amara has recommendations and a review, and no interview practice").isEqualTo(NextStep.INTERVIEW);
        assertThat(practise.careerId()).as("her own top career").isEqualTo("C001");
        jdbc.update("INSERT INTO conversations (user_id, started_at, kind, career_id) VALUES (?, now(), 'INTERVIEW', 'C001')", amara);
        assertThat(suggestion.forUser(amara)).as("all four done").isNull();
        recommendation(brian, "C003", "C001");
        NextStep review = suggestion.forUser(brian);
        assertThat(review.target()).isEqualTo(NextStep.CV_REVIEW);
        assertThat(review.careerId()).as("brian's own top career").isEqualTo("C003");
        assertThat(suggestion.forUser(amara)).as("brian's recommendations do not reach amara").isNull();
        jdbc.update("INSERT INTO coaching_runs (user_id, career_id, cv_text, status, created_at, updated_at) "
                + "VALUES (?, 'C001', 'cv', 'DONE', now(), now())", brian);
        assertThat(suggestion.forUser(brian).target()).as("amara's interview session is not brian's").isEqualTo(NextStep.INTERVIEW);
    }

    /**
     * The assistant's tools (Decision 92(b)): each reads the student the turn's session names, which the turn took from the token, and
     * no argument can name anyone else. A model that writes another student's identifier into a call still gets the caller's data.
     */
    @Test
    void everyToolThatReadsAStudentReadsTheCallerOnlyWhateverTheArgumentsSay() {
        AssistantToolbox.Session brians = new AssistantToolbox.Session(brian, ConversationState.empty(), 1, 1);
        String profile = tools.run(new com.careerguidance.backend.conversation.ChatModel.ToolCall("1", AssistantToolbox.GET_PROFILE,
                "{\"user_id\": " + amara + ", \"student\": \"amara@strathmore.edu\"}"), brians, TurnListener.NONE);
        String review = tools.run(new com.careerguidance.backend.conversation.ChatModel.ToolCall("2", AssistantToolbox.GET_CV_REVIEW,
                "{\"user_id\": " + amara + "}"), brians, TurnListener.NONE);
        String next = tools.run(new com.careerguidance.backend.conversation.ChatModel.ToolCall("3", AssistantToolbox.NEXT_STEPS, "{}"),
                brians, TurnListener.NONE);
        String interests = tools.run(new com.careerguidance.backend.conversation.ChatModel.ToolCall("4",
                AssistantToolbox.GET_INTEREST_RESULT, "{\"user_id\": " + amara + "}"), brians, TurnListener.NONE);

        assertThat(profile).contains("Marine Engineering", "Welding", "ships").doesNotContain("BBIT").doesNotContain("Python");
        assertThat(review).as("brian has no review, and amara's is not his").contains("no CV coaching").doesNotContain("Mathematics");
        assertThat(brians.cards).as("so no review card either").isEmpty();
        assertThat(next).contains("CV coaching runs done: 0").doesNotContain("Career 1");
        assertThat(interests).contains("has not taken the interest check");

        AssistantToolbox.Session amaras = new AssistantToolbox.Session(amara, ConversationState.empty(), 1, 1);
        String hers = tools.run(new com.careerguidance.backend.conversation.ChatModel.ToolCall("5", AssistantToolbox.GET_CV_REVIEW, "{}"),
                amaras, TurnListener.NONE);
        assertThat(hers).contains("Career 2", "Mathematics", "Writing");
        assertThat(amaras.cards.get(0).type()).isEqualTo(Card.LAST_CV_REVIEW);
    }

    /** A proposal is a card the student presses; the tool changes nothing, and it reads the caller's profile to offer only what is new. */
    @Test
    void aProposedChangeIsACardAndNothingIsSaved() {
        AssistantToolbox.Session brians = new AssistantToolbox.Session(brian, ConversationState.empty(), 1, 1);
        String said = tools.run(new com.careerguidance.backend.conversation.ChatModel.ToolCall("1",
                AssistantToolbox.PROPOSE_PROFILE_CHANGE, "{\"add_skills\": [\"Welding\", \"Python\"]}"), brians, TurnListener.NONE);

        assertThat(said).contains("Python").contains("Nothing changes unless they press Add");
        assertThat(brians.cards).singleElement().satisfies(card -> {
            assertThat(card.type()).isEqualTo(Card.CONFIRM);
            assertThat(card.data().get("skills")).as("Welding is already his").isEqualTo(java.util.List.of("Python"));
        });
        assertThat(jdbc.queryForObject("SELECT coalesce(string_agg(title, ','), '') FROM record_entries WHERE user_id = ? "
                + "AND kind = 'skill'", String.class, brian))
                .doesNotContain("Python");
    }

    // ----- fixtures -----------------------------------------------------------------------------------------

    private long student(String email) {
        return jdbc.queryForObject("INSERT INTO users (email, role) VALUES (?, 'STUDENT') RETURNING user_id", Long.class,
                email);
    }

    private void profile(long user, String skills, String interests, String programme, String routes) {
        jdbc.update("INSERT INTO student_profiles (user_id, interests, course_history, "
                + "personal_constraints) VALUES (?, CAST(? AS jsonb), CAST(? AS jsonb), "
                + "CAST(? AS jsonb))", user, interests,
                "{\"programme\": \"" + programme + "\", \"courses\": []}", routes);
        // Decision 136: a student's skills are the record's skill entries
        jdbc.update("INSERT INTO record_entries (user_id, kind, title, lines, source, created_at, updated_at) "
                + "SELECT ?, 'skill', s, '[]'::jsonb, 'form', now(), now() FROM jsonb_array_elements_text(CAST(? AS jsonb)) s", user, skills);
    }

    private void recommendation(long user, String... careers) {
        long profileId = jdbc.queryForObject("SELECT student_profile_id FROM student_profiles WHERE user_id = ?",
                Long.class, user);
        long id = jdbc.queryForObject("INSERT INTO recommendations (student_profile_id, created_at, dataset_version, "
                + "ranking_config) VALUES (?, now(), 'test', 'cfg') RETURNING recommendation_id", Long.class, profileId);
        for (int i = 0; i < careers.length; i++) {
            jdbc.update("INSERT INTO recommendation_items (recommendation_id, career_id, rank, similarity_score) "
                    + "VALUES (?, ?, ?, 0.5)", id, careers[i], i + 1);
        }
    }

    /** A finished coaching run for the career: Mathematics not shown, Writing shown (Decision 98's parts). */
    private void coachingRun(long user, String career) {
        jdbc.update("INSERT INTO coaching_runs (user_id, career_id, cv_text, status, parts, created_at, updated_at) "
                + "VALUES (?, ?, 'cv text', 'DONE', CAST(? AS jsonb), now(), now())", user, career,
                "{\"requirements\": {\"status\": \"done\", \"items\": [{\"id\": \"R1\", \"text\": \"Mathematics\"}, "
                        + "{\"id\": \"R2\", \"text\": \"Writing\"}]}, \"evidence\": {\"status\": \"done\", \"items\": "
                        + "[{\"requirement\": \"R1\", \"status\": \"missing\", \"quotes\": []}, {\"requirement\": \"R2\", "
                        + "\"status\": \"shown\", \"quotes\": [\"I wrote\"]}]}}");
    }
}
