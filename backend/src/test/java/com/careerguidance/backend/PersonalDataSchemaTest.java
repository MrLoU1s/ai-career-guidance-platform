package com.careerguidance.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * FR-10 rule 8 (Decision 55(g)): deleting a student's {@code users} row must remove every record held for them,
 * now and after Sprints 2 to 4 add recommendations, interview sessions and CV reviews. The deletion relies on
 * {@code ON DELETE CASCADE} and on nothing else, so this test reads the schema Flyway built and fails the build
 * when a table is neither the {@code users} table, nor reachable from it by a chain of cascading foreign keys, nor
 * named below as holding no student's data. A future table cannot silently outlive a deletion.
 *
 * <p>The graph check is a plain method over plain values, so its own behaviour is shown on invented schemas as
 * well as on the real one.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class PersonalDataSchemaTest {

    /**
     * Tables that hold no student's data, each with the reason. Adding a table here is a decision, not a
     * convenience: a table that carries a student's data belongs under {@code users} instead.
     */
    static final Set<String> HOLDS_NO_STUDENT_DATA = Set.of(
            "flyway_schema_history", // Flyway's own record of applied migrations
            "kb_passages",           // the curated knowledge base (DR-05): FR-10 must leave it untouched
            "career_records",        // the curated careers dataset (DR-05; Decision 56): FR-10 must leave it untouched
            // Direction profiles (Decision 149, V35): one per career title outside the catalogue, written by the model from the title,
            // a general entry text and catalogue careers' checked data, never from a student's data, and shared by every student who
            // chooses that title. No user id; runs, sessions and versions point at a row with ON DELETE SET NULL and keep the title.
            // A deletion has nothing of the student's to remove here, and a purge leaves the profiles, as it leaves the catalogue.
            // DirectionTargetsIntegrationTest proves a profile's prompt carries nothing of the student's.
            "direction_profiles",
            // The anonymous rows of the interest check's pilot (Decision 89(d)): a random key, the week, the instrument and the answers,
            // with no user, so no key can lead to an account and the cascade has nothing to remove. FR-10's purge empties the table
            // itself (AdminPersonalDataService.purgeStudents), which InterestPilotIntegrationTest proves; deleting one student cannot,
            // because no row says whose it is, and the consent box says so.
            "interest_pilot_responses",
            // The six-digit codes of sign-up and password recovery (Decision 134, V31). A code is asked for before its account may exist,
            // so a row cannot hang from users; it therefore names nobody: a keyed hash of the address, a keyed hash of the code, the
            // purpose and the times, readable only with the server's key. Rows go within a day, and FR-10's purge empties the table
            // (AdminPersonalDataService.purgeStudents). AccountIntegrationTest proves a row holds neither the address nor the code.
            "account_codes",
            // The gap log (item X3): daily counts of questions the knowledge base did not cover and answers marked "not helpful", by topic
            // and knowledge-base version, with no user and no student text, so nothing in it can lead to a person and a deletion has
            // nothing to remove. FeedbackIntegrationTest proves it names no one. Since Decision 150 (V36) it also counts, under the
            // kind DIRECTION, the acts on a career outside the catalogue by its normalised title: the same shape, a count by day, so a
            // deletion has nothing of the student's to remove here either, and a purge leaves it (the test below names its columns).
            "gap_log",
            // What the hosted model was asked and what it cost, in tokens (Decision 90, V14): no text. Its key to users is ON DELETE SET NULL,
            // so deleting a student cuts the row's link to them and keeps the cost record, which then describes nobody (DR-08).
            // LlmUsageIntegrationTest proves the link is cut; the real-schema test below allows exactly this non-cascading key.
            "llm_usage",
            // One row for each web search sent (Decision 92, V15): the day, which pass and how many results, and no query text. Its
            // key to users is ON DELETE SET NULL for the same reason as llm_usage's, and is asserted below as well.
            "web_search_usage",
            // What an administrator did (Decision 153, V37): the administrator's account number, the action, the account concerned as a bare
            // number, a count and the time. No address, no name, no key to users, so a deletion neither cascades into it nor is blocked by it,
            // and the number of a deleted student leads nowhere. AdminHardeningIntegrationTest proves a deletion leaves its row.
            "admin_actions",
            // A setting the administrator changes while the server runs (Decision 154, V38): a name and a value, such as whether sign-up is
            // open. It holds nothing about any student and has no key to users.
            "app_settings");

    /** One foreign key: {@code child} refers to {@code parent}, and deleting the parent does or does not cascade. */
    record Edge(String child, String parent, boolean cascades) {
    }

    /** Every table reachable from {@code users} through cascading keys, {@code users} included. */
    static Set<String> covered(List<Edge> edges) {
        Set<String> covered = new HashSet<>(Set.of("users"));
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Edge edge : edges) {
                if (edge.cascades() && covered.contains(edge.parent()) && covered.add(edge.child())) {
                    grew = true;
                }
            }
        }
        return covered;
    }

    /** What is wrong with the schema for FR-10, in words; empty when every table is accounted for. */
    static List<String> problems(Set<String> tables, List<Edge> edges, Set<String> notPersonal) {
        Set<String> covered = covered(edges);
        List<String> problems = new ArrayList<>();
        for (String table : tables) {
            if (!covered.contains(table) && !notPersonal.contains(table)) {
                problems.add(table + " is not reached from users by cascading foreign keys and is not listed as "
                        + "holding no student's data: deleting a student would leave its rows behind");
            }
        }
        for (Edge edge : edges) {
            if (!edge.cascades() && covered.contains(edge.parent())) {
                problems.add(edge.child() + " refers to " + edge.parent() + " without ON DELETE CASCADE: "
                        + "deleting a student would be refused, or would leave rows behind");
            }
        }
        return problems;
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private com.careerguidance.backend.account.StudentDataExport studentCopy;

    // ===== the real schema ====================================================================================

    /**
     * Decision 154: "Download my data" is built from the same foreign keys the deletion relies on, so the copy holds exactly the tables
     * whose rows a deletion removes (less the one that holds only hashes of one-time tokens), plus the two usage tables that name a student
     * with a link cut on deletion. A table added for a later feature joins the copy, or this test fails; and every statement of the copy
     * runs against the real schema here, with no student's rows needed.
     */
    @Test
    void theCopyAStudentCanDownloadHoldsEveryTableTheDeletionRemoves() {
        List<Edge> edges = jdbc.query("SELECT conrelid::regclass::text AS child, confrelid::regclass::text AS parent, "
                + "confdeltype = 'c' AS cascades FROM pg_constraint WHERE contype = 'f' AND connamespace = 'public'::regnamespace",
                (row, i) -> new Edge(row.getString("child"), row.getString("parent"), row.getBoolean("cascades")));
        Set<String> expected = new HashSet<>(covered(edges));
        expected.removeAll(com.careerguidance.backend.account.StudentDataExport.NOT_EXPORTED);
        expected.addAll(com.careerguidance.backend.account.StudentDataExport.COUNTS_ONLY);

        assertThat(new HashSet<>(studentCopy.tables())).isEqualTo(expected);
        assertThat(studentCopy.tables()).doesNotContain("password_tokens", "kb_passages", "career_records", "gap_log", "account_codes",
                "admin_actions", "app_settings", "interest_pilot_responses");

        Long id = jdbc.queryForObject("INSERT INTO users (email, role, active, token_version, consented_at, consent_version) "
                + "VALUES ('copy.schema@strathmore.edu', 'STUDENT', true, 0, now(), 1) RETURNING user_id", Long.class);
        try {
            assertThat(studentCopy.export(id).toString()).contains("copy.schema@strathmore.edu").doesNotContain("password_hash");
        }
        finally {
            jdbc.update("DELETE FROM users WHERE user_id = ?", id);
        }
    }

    @Test
    void everyTableInTheRealSchemaIsAccountedForByTheDeletion() {
        Set<String> tables = new HashSet<>(jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE'", String.class));
        List<Edge> edges = jdbc.query("SELECT conrelid::regclass::text AS child, confrelid::regclass::text AS parent, "
                + "confdeltype = 'c' AS cascades FROM pg_constraint "
                + "WHERE contype = 'f' AND connamespace = 'public'::regnamespace",
                (row, i) -> new Edge(row.getString("child"), row.getString("parent"), row.getBoolean("cascades")));
        // llm_usage's key is ON DELETE SET NULL on purpose (see HOLDS_NO_STUDENT_DATA); that it is exactly that is asserted here
        assertThat(jdbc.queryForObject("SELECT confdeltype FROM pg_constraint WHERE conname = 'fk_llm_usage_user'", String.class))
                .isEqualTo("n");
        assertThat(jdbc.queryForObject("SELECT confdeltype FROM pg_constraint WHERE conname = 'fk_web_search_usage_user'",
                String.class)).isEqualTo("n");
        edges = new ArrayList<>(edges);
        edges.removeIf(edge -> edge.child().equals("llm_usage") || edge.child().equals("web_search_usage"));
        // A coaching run keeps its own copy of a job description, so deleting the job description only clears the run's link to
        // it (Decision 98); the run itself cascades from users, so the deletion still removes it. That the key is exactly that:
        assertThat(jdbc.queryForObject("SELECT confdeltype FROM pg_constraint WHERE conrelid = 'coaching_runs'::regclass "
                + "AND confrelid = 'job_descriptions'::regclass", String.class)).isEqualTo("n");
        edges.removeIf(edge -> edge.child().equals("coaching_runs") && edge.parent().equals("job_descriptions"));
        // A practice session keeps its own copy of the job description too (Decision 99), and cascades from users the same way.
        assertThat(jdbc.queryForObject("SELECT confdeltype FROM pg_constraint WHERE conrelid = 'interview_sessions'::regclass "
                + "AND confrelid = 'job_descriptions'::regclass", String.class)).isEqualTo("n");
        edges.removeIf(edge -> edge.child().equals("interview_sessions") && edge.parent().equals("job_descriptions"));
        // FR-13 (V25): a CV version names a kept job description, and a coaching run the version it coached; deleting the job
        // description or the version only clears the link, because the version and the run each cascade from users themselves.
        for (String[] link : List.of(new String[] {"cv_versions", "job_descriptions"}, new String[] {"coaching_runs", "cv_versions"})) {
            assertThat(jdbc.queryForObject("SELECT confdeltype FROM pg_constraint WHERE conrelid = ?::regclass AND confrelid = "
                    + "?::regclass", String.class, link[0], link[1])).as(link[0] + " -> " + link[1]).isEqualTo("n");
            edges.removeIf(edge -> edge.child().equals(link[0]) && edge.parent().equals(link[1]));
        }

        // The check is not vacuous: today's student tables are found by walking the keys, including the two
        // recommendation tables Sprint 2 adds (task 5.3), which hang from the profile, not from users directly, and
        // the student's record of Sprint 7B. (Version 1's cv_reviews were dropped by V26, Decision 110.)
        assertThat(covered(edges)).contains("users", "student_profiles", "password_tokens", "conversations", "messages",
                "recommendations", "recommendation_items", "record_entries", "job_descriptions", "coaching_runs", "student_facts",
                "student_welcome", "conversation_summaries",
                "interest_results", "interest_checks", "interest_facets", "interview_sessions");
        // and the pilot's anonymous table is the one table outside the cascade, named above with its reason
        assertThat(covered(edges)).doesNotContain("interest_pilot_responses");
        assertThat(tables).contains("users", "kb_passages", "messages", "career_records", "recommendations",
                "recommendation_items", "record_entries").doesNotContain("cv_reviews");

        assertThat(problems(tables, edges, HOLDS_NO_STUDENT_DATA)).isEmpty();
    }

    /**
     * The assistant's state, interview career and message meta live on rows that are already covered, and its memory and
     * rolling summaries on tables that are (Decision 80), so the deletion removes them with the student (Decision 64, item B5). Naming them here means a column dropped or moved to a
     * table outside the cascade fails this test instead of quietly outliving a student. The same holds for the interest check's
     * result (Decision 83(c)): six scores, the instrument, its scale and the date, and no column for an answer to an item.
     */
    @Test
    void theAssistantsPersonalColumnsAreOnTablesTheDeletionCovers() {
        List<Edge> edges = jdbc.query("SELECT conrelid::regclass::text AS child, confrelid::regclass::text AS parent, "
                + "confdeltype = 'c' AS cascades FROM pg_constraint "
                + "WHERE contype = 'f' AND connamespace = 'public'::regnamespace",
                (row, i) -> new Edge(row.getString("child"), row.getString("parent"), row.getBoolean("cascades")));
        Set<String> covered = covered(edges);

        for (String column : List.of("conversations.state", "conversations.kind", "conversations.career_id", "messages.meta",
                "messages.trace",
                "messages.helpful", "messages.grounding", "student_facts.content", "student_facts.embedding", "student_facts.evidence",
                "student_welcome.greeting", "student_welcome.follow_ups", "conversations.recap", "conversation_summaries.content",
                "users.memory_enabled", "interest_results.score_r", "interest_results.score_i", "interest_results.score_a",
                "interest_results.score_s", "interest_results.score_e", "interest_results.score_c",
                "interest_results.instrument", "interest_results.scale", "interest_results.taken_at", "interest_facets.content",
                "interest_facets.position", "interest_facets.source", "interest_facets.created_at")) {
            String[] parts = column.split("\\.");
            Integer found = jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                    + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?", Integer.class, parts[0],
                    parts[1]);
            assertThat(found).as(column + " exists").isEqualTo(1);
            assertThat(covered).as(parts[0] + " is reached from users by cascading keys").contains(parts[0]);
        }
    }

    /**
     * Decision 83(c): the interest check keeps six sums and the date, "not your answer to each question", which the consent
     * statement promises. A column that could hold an answer would break the promise, so the table's columns are exactly these.
     */
    @Test
    void theInterestResultHoldsNoAnswerToAnyItem() {
        List<String> columns = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = 'interest_results' ORDER BY ordinal_position", String.class);

        assertThat(columns).containsExactly("user_id", "score_r", "score_i", "score_a", "score_s", "score_e", "score_c",
                "instrument", "scale", "taken_at");
    }

    /**
     * Decision 95(c): the interest check's second part keeps only the facets the student kept, in {@code interest_facets}, which hangs
     * from users, and nothing of the questions or the answers to them; Decision 89's card table is gone with its answers. The pilot's
     * table holds the instrument, the 30 answers, a random key and the Monday of the week: no user, no exact time and no facet, so
     * that a row cannot be matched to an account or to an {@code interest_results.taken_at}.
     */
    @Test
    void theInterestTablesHoldExactlyWhatDecisions95And102Name() {
        // Decision 102(a), V22: a direction and a strength, both set by the model, both null until then
        // Decision 146 (V34): a line kept from the check's second layer names its strand within a field
        assertThat(columnsOf("interest_facets")).containsExactly("facet_id", "user_id", "position", "content", "source", "created_at",
                "direction", "strength", "kind", "strand");
        // Decision 102, R-5 (V24): the adaptive check keeps when, the bank's version and the summary's letters, never an answer
        assertThat(columnsOf("interest_checks")).containsExactly("user_id", "bank_version", "leaning", "taken_at");
        assertThat(jdbc.queryForObject("SELECT confrelid::regclass::text FROM pg_constraint WHERE contype = 'f' "
                + "AND conrelid = 'interest_checks'::regclass", String.class)).isEqualTo("users");
        assertThat(columnsOf("interest_cards")).isEmpty();
        assertThat(columnsOf("interest_pilot_responses")).containsExactly("response_id", "collected_week", "instrument",
                "item_answers");
        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns WHERE table_name = 'interest_pilot_responses' "
                + "AND column_name = 'collected_week'", String.class)).isEqualTo("date");
        assertThat(jdbc.queryForObject("SELECT confrelid::regclass::text FROM pg_constraint WHERE contype = 'f' "
                + "AND conrelid = 'interest_facets'::regclass", String.class)).isEqualTo("users");
    }

    /**
     * Decision 150 (V35, V36): what a student does with a career outside the catalogue is held on rows that cascade from {@code users},
     * so a deletion takes it with the account, and the two shared tables hold nothing personal. The columns are named here, so one added
     * or moved to a table outside the cascade fails this test instead of quietly outliving a student.
     */
    @Test
    void whatAStudentDoesWithADirectionIsOnTablesTheDeletionCoversAndTheSharedTablesHoldNoUser() {
        List<Edge> edges = jdbc.query("SELECT conrelid::regclass::text AS child, confrelid::regclass::text AS parent, "
                + "confdeltype = 'c' AS cascades FROM pg_constraint "
                + "WHERE contype = 'f' AND connamespace = 'public'::regnamespace",
                (row, i) -> new Edge(row.getString("child"), row.getString("parent"), row.getBoolean("cascades")));
        Set<String> covered = covered(edges);

        // the student's own: a run, a session, a CV version (its target) and a mark (a decision item, by the direction's title)
        for (String column : List.of("coaching_runs.target_kind", "coaching_runs.direction_profile_id", "coaching_runs.target_title",
                "interview_sessions.target_kind", "interview_sessions.direction_profile_id", "interview_sessions.target_title",
                "cv_versions.target", "student_facts.topic", "student_facts.content")) {
            String[] parts = column.split("\\.");
            assertThat(columnsOf(parts[0])).as(column + " exists").contains(parts[1]);
            assertThat(covered).as(parts[0] + " is reached from users by cascading keys").contains(parts[0]);
        }
        // the shared profiles carry no user and no student text; the gap log's counts carry none either
        assertThat(columnsOf("direction_profiles")).containsExactly("direction_profile_id", "title_key", "title", "description", "skills",
                "knowledge", "tools", "activities", "field_id", "nearest", "prompt_version", "created_at");
        assertThat(columnsOf("gap_log")).containsExactly("day", "kind", "topic", "kb_version", "count", "source_url");
        assertThat(covered).doesNotContain("direction_profiles", "gap_log");
        // a run, a session and a version only point at a profile: deleting a profile (RUNBOOK) clears the link and keeps the title
        for (String child : List.of("coaching_runs", "interview_sessions")) {
            assertThat(jdbc.queryForObject("SELECT confdeltype FROM pg_constraint WHERE conrelid = ?::regclass AND confrelid = "
                    + "'direction_profiles'::regclass", String.class, child)).as(child + " -> direction_profiles").isEqualTo("n");
        }
        // the gap log accepts the new kind and still no other
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) VALUES (current_date, 'DIRECTION', 'test direction', "
                + "'schema-test', 1)");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM gap_log WHERE topic = 'test direction'", Integer.class)).isEqualTo(1);
        jdbc.update("DELETE FROM gap_log WHERE topic = 'test direction'");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) "
                + "VALUES (current_date, 'STUDENT', 'x', 'y', 1)")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    private List<String> columnsOf(String table) {
        return jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' "
                + "AND table_name = ? ORDER BY ordinal_position", String.class, table);
    }

    // ===== the check itself, on invented schemas ==============================================================

    @Test
    void aChainOfCascadingKeysCoversEveryTableOnIt() {
        List<Edge> edges = List.of(new Edge("recommendations", "users", true),
                new Edge("recommendation_items", "recommendations", true),
                new Edge("recommendation_items", "career_records", false));

        assertThat(covered(edges)).containsExactlyInAnyOrder("users", "recommendations", "recommendation_items");
        assertThat(problems(Set.of("users", "recommendations", "recommendation_items", "career_records"), edges,
                Set.of("career_records"))).isEmpty();
    }

    @Test
    void aTableWithNoKeyBackToUsersIsReported() {
        List<Edge> edges = List.of(new Edge("conversations", "users", true));

        assertThat(problems(Set.of("users", "conversations", "notes"), edges, Set.of()))
                .singleElement().asString().startsWith("notes is not reached");
    }

    @Test
    void aKeyToUsersWithoutCascadeIsReportedTwice() {
        List<Edge> edges = List.of(new Edge("interview_sessions", "users", false));

        assertThat(problems(Set.of("users", "interview_sessions"), edges, Set.of()))
                .hasSize(2)
                .anyMatch(p -> p.startsWith("interview_sessions is not reached"))
                .anyMatch(p -> p.startsWith("interview_sessions refers to users without ON DELETE CASCADE"));
    }

    @Test
    void aBrokenLinkInTheMiddleOfAChainIsReported() {
        List<Edge> edges = List.of(new Edge("interview_sessions", "users", true),
                new Edge("interview_turns", "interview_sessions", false));

        assertThat(problems(Set.of("users", "interview_sessions", "interview_turns"), edges, Set.of()))
                .anyMatch(p -> p.startsWith("interview_turns refers to interview_sessions without ON DELETE CASCADE"));
    }

    @Test
    void aTableListedAsHoldingNoStudentDataIsNotReported() {
        assertThat(problems(Set.of("users", "kb_passages"), List.of(), Set.of("kb_passages"))).isEmpty();
    }
}
