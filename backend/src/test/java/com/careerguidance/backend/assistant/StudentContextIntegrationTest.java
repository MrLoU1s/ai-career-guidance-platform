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
@SpringBootTest(properties = "app.assistant.intent.preload=false")
@Import(PostgresTestcontainersConfiguration.class)
class StudentContextIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StudentContext context;
    @Autowired
    private StarterQuestions starters;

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
        cvReview(amara, "C002", "[{\"skill\": \"Mathematics\", \"shown\": false, \"quote\": \"\"}, "
                + "{\"skill\": \"Writing\", \"shown\": true, \"quote\": \"I wrote\"}]");

        profile(brian, "[\"Welding\"]", "[\"ships\"]", "Marine Engineering", "[]");
    }

    @Test
    void aStudentsBlockHoldsTheirProfileTheirLatestTopThreeAndTheirLatestReviewsGaps() {
        String block = context.blockFor(amara);

        assertThat(block).isEqualTo("Programme: BBIT. Skills: Python, SQL. Interests: data analysis. "
                + "Would like to avoid extra professional or licensure exams. "
                + "Last recommended careers: Career 1, Career 2, Career 3. "
                + "Last CV review, for Career 2, did not clearly show: Mathematics.");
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

    // ----- fixtures -----------------------------------------------------------------------------------------

    private long student(String email) {
        return jdbc.queryForObject("INSERT INTO users (email, role) VALUES (?, 'STUDENT') RETURNING user_id", Long.class,
                email);
    }

    private void profile(long user, String skills, String interests, String programme, String routes) {
        jdbc.update("INSERT INTO student_profiles (user_id, declared_skills, interests, course_history, "
                + "personal_constraints) VALUES (?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), "
                + "CAST(? AS jsonb))", user, skills, interests,
                "{\"programme\": \"" + programme + "\", \"courses\": []}", routes);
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

    private void cvReview(long user, String career, String relevance) {
        jdbc.update("INSERT INTO cv_reviews (user_id, career_id, submitted_cv, structured_feedback, grounding, created_at) "
                + "VALUES (?, ?, 'cv text', CAST(? AS jsonb), '{}'::jsonb, now())", user, career,
                "{\"content\": [], \"structure\": [], \"presentation\": [], \"relevance\": " + relevance + "}");
    }
}
