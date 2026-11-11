package com.careerguidance.backend.record;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * V30 (Sprint 8E.7; Decisions 136 and 137) on a database that already holds records, CVs and profiles in the shapes the deployed one
 * holds: the migration must carry every entry and every CV over without loss, and every skill into the record once. A fresh database
 * cannot show this, so this one migrates to version 29, inserts the shapes as Sprint 7B to 8E.4 saved them, then migrates on
 * (sprint-8e-specification.md, FR-13 acceptance test 11).
 */
class RecordCarryOverMigrationTest {

    private static final String ENTRIES = "SELECT record_entry_id, user_id, kind, title, organisation, start_text, end_text, "
            + "lines::text AS lines, link, status, source, requirement, created_at::text AS created_at, updated_at::text AS updated_at "
            + "FROM record_entries WHERE record_entry_id <= ? ORDER BY record_entry_id";
    private static final String VERSIONS = "SELECT cv_version_id, user_id, name, job_description_id, profile_text, entries::text AS entries, "
            + "wording::text AS wording, created_at::text AS created_at, updated_at::text AS updated_at FROM cv_versions "
            + "ORDER BY cv_version_id";

    @Test
    void everyEntryAndCvReadsBackUnchangedAndEverySkillIsInTheRecordOnce() {
        try (PostgreSQLContainer db = new PostgreSQLContainer(
                DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres"))) {
            db.start();
            Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()).target("29").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));

            long amina = student(jdbc, "amina@example.com");
            long brian = student(jdbc, "brian@example.com");
            long chebet = student(jdbc, "chebet@example.com");
            long daudi = student(jdbc, "daudi@example.com");

            // every kind, with every optional field set and unset, quotes, an apostrophe, non-Latin letters and an empty list of lines
            entry(jdbc, amina, "education", "BSc Informatics and Computer Science", "Strathmore University", "Sept 2023", "2027",
                    "[\"Relevant units: Databases, Statistics\"]", null, null, "form", null);
            entry(jdbc, amina, "work", "Data intern", "Kenya National Bureau of Statistics", "May 2025", "Aug 2025",
                    "[\"Cleaned the county's \\\"labour force\\\" tables\", \"Résumé of findings sent to the Wizara ya Fedha\"]", null, null,
                    "cv", null);
            entry(jdbc, amina, "project", "Statement Forge", null, null, null, "[\"Reads PDF statements from 3 banks into one ledger\"]",
                    "https://github.com/amina-w/statement-forge", "built", "conversation", null);
            entry(jdbc, amina, "project", "County budget dashboard", "Course project", "2026", null, "[]", null, "suggested", "coaching",
                    "Experience building dashboards in Power BI");
            entry(jdbc, amina, "activity", "Treasurer", "Strathmore Statistics Society", "2024", "Present", "[\"Kept the books for 60 members\"]",
                    "https://example.org/society", null, "story", null);
            entry(jdbc, amina, "certification", "Google Data Analytics Certificate", "Coursera", null, "2025", "[]", null, null, "form", null);
            long sql = entry(jdbc, amina, "skill", "SQL", null, null, null, "[]", null, null, "form", null);
            long last = entry(jdbc, amina, "skill", "A skill named at far more than forty characters, as the record once allowed it to be",
                    null, null, null, "[]", null, null, "cv", null);
            jdbc.update("INSERT INTO cv_versions (user_id, name, profile_text, entries, wording, created_at, updated_at) VALUES (?, ?, ?, "
                    + "CAST(? AS jsonb), CAST(? AS jsonb), now(), now())", amina, "CV for Data Analyst", "Final-year student.\nTwo projects.",
                    "[3, 1, " + sql + "]", "{\"3\": [\"Built a service that reads statements from 3 banks\"]}");
            jdbc.update("INSERT INTO cv_versions (user_id, name, created_at, updated_at) VALUES (?, 'Empty CV', now(), now())", amina);

            // amina's profile repeats a record skill in another case and adds two; brian has a profile and no record; chebet's profile
            // repeats itself and holds a blank; daudi has a record skill and no profile
            profile(jdbc, amina, "[\"sql\", \"Python\", \"Power BI\"]");
            profile(jdbc, brian, "[\"Welding\", \"Technical drawing\"]");
            profile(jdbc, chebet, "[\"Excel\", \" excel \", \"  \", \"Writing\"]");
            entry(jdbc, daudi, "skill", "Git", null, null, null, "[]", null, null, "form", null);
            long lastBefore = jdbc.queryForObject("SELECT max(record_entry_id) FROM record_entries", Long.class);

            List<Map<String, Object>> entriesBefore = jdbc.queryForList(ENTRIES, lastBefore);
            List<Map<String, Object>> versionsBefore = jdbc.queryForList(VERSIONS);
            assertThat(entriesBefore).hasSize(9);

            Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()).load().migrate();

            assertThat(jdbc.queryForList(ENTRIES, lastBefore)).as("every entry that was there reads back exactly as it was")
                    .isEqualTo(entriesBefore);
            assertThat(jdbc.queryForList(VERSIONS)).as("every CV reads back exactly as it was").isEqualTo(versionsBefore);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM record_entries WHERE location IS NOT NULL", Integer.class))
                    .as("no location is invented").isZero();

            assertThat(skills(jdbc, amina)).as("the record's own skills first, then the profile's new ones in its order, none twice")
                    .containsExactly("SQL", "A skill named at far more than forty characters, as the record once allowed it to be",
                            "Python", "Power BI");
            assertThat(skills(jdbc, brian)).containsExactly("Welding", "Technical drawing");
            assertThat(skills(jdbc, chebet)).as("a repeat and a blank are not carried").containsExactly("Excel", "Writing");
            assertThat(skills(jdbc, daudi)).containsExactly("Git");
            assertThat(last).isLessThan(jdbc.queryForObject("SELECT min(record_entry_id) FROM record_entries WHERE user_id = ? "
                    + "AND title = 'Python'", Long.class, amina));

            assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'student_profiles' "
                    + "AND column_name = 'declared_skills'", Integer.class)).as("the profile's own list is gone").isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles", Integer.class)).as("no profile is dropped").isEqualTo(3);
        }
    }

    private static List<String> skills(JdbcTemplate jdbc, long userId) {
        return jdbc.queryForList("SELECT title FROM record_entries WHERE user_id = ? AND kind = 'skill' ORDER BY created_at, "
                + "record_entry_id", String.class, userId);
    }

    private static long student(JdbcTemplate jdbc, String email) {
        return jdbc.queryForObject("INSERT INTO users (email, role) VALUES (?, 'STUDENT') RETURNING user_id", Long.class, email);
    }

    private static void profile(JdbcTemplate jdbc, long userId, String skills) {
        jdbc.update("INSERT INTO student_profiles (user_id, declared_skills) VALUES (?, CAST(? AS jsonb))", userId, skills);
    }

    private static long entry(JdbcTemplate jdbc, long userId, String kind, String title, String organisation, String start, String end,
            String lines, String link, String status, String source, String requirement) {
        return jdbc.queryForObject("INSERT INTO record_entries (user_id, kind, title, organisation, start_text, end_text, lines, link, "
                + "status, source, requirement, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, "
                + "now() - interval '1 day', now() - interval '1 hour') RETURNING record_entry_id", Long.class, userId, kind, title,
                organisation, start, end, lines, link, status, source, requirement);
    }
}
