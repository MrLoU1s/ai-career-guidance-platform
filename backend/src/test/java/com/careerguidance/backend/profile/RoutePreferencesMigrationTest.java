package com.careerguidance.backend.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * V5 (Decision 46, moved forward by Decision 53, D7) on a database that already holds free-text constraints, which
 * is what the deployed one may hold. A fresh database cannot show this: every other test migrates an empty schema.
 * So this one migrates to version 4, inserts profiles the way Sprint 1a saved them, then migrates on.
 */
class RoutePreferencesMigrationTest {

    @Test
    void freeTextIsClearedTickedPreferencesAreKeptAndTheDatabaseRefusesFreeTextAfterwards() {
        try (PostgreSQLContainer db = new PostgreSQLContainer(
                DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres"))) {
            db.start();
            Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
                    .target("4").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(
                    new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));

            long onlyText = profile(jdbc, "only.text@strathmore.edu", "[\"Prefer to stay in Nairobi\"]");
            long mixed = profile(jdbc, "mixed@strathmore.edu", "[\"avoid-internship\", \"Evening study only\"]");
            long ticked = profile(jdbc, "ticked@strathmore.edu", "[\"avoid-exam\"]");
            long both = profile(jdbc, "both@strathmore.edu", "[\"avoid-internship\", \"avoid-exam\"]");
            long empty = profile(jdbc, "empty@strathmore.edu", "[]");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles "
                    + "WHERE NOT (personal_constraints <@ '[\"avoid-internship\",\"avoid-exam\"]'::jsonb)",
                    Integer.class)).as("profiles the migration must clear, counted beforehand").isEqualTo(2);

            Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()).load().migrate();

            assertThat(constraints(jdbc, onlyText)).isEqualTo("[]");
            assertThat(constraints(jdbc, mixed)).as("a list holding any free text is cleared whole").isEqualTo("[]");
            assertThat(constraints(jdbc, ticked)).isEqualTo("[\"avoid-exam\"]");
            assertThat(constraints(jdbc, both)).isEqualTo("[\"avoid-internship\", \"avoid-exam\"]");
            assertThat(constraints(jdbc, empty)).isEqualTo("[]");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles", Integer.class))
                    .as("no profile row is dropped, only free text").isEqualTo(5);
            // the skills were untouched by that migration; V30 has since carried them into the record (Decision 136)
            assertThat(jdbc.queryForMap("SELECT title AS skills FROM record_entries WHERE user_id = ? AND kind = 'skill'",
                    onlyText)).as("the other groups are untouched").isEqualTo(Map.of("skills", "SQL"));

            assertThatThrownBy(() -> jdbc.update("UPDATE student_profiles SET personal_constraints = "
                    + "'[\"Prefer to stay in Nairobi\"]'::jsonb WHERE user_id = ?", ticked))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private static long profile(JdbcTemplate jdbc, String email, String constraintsJson) {
        Long userId = jdbc.queryForObject(
                "INSERT INTO users (email, role) VALUES (?, 'STUDENT') RETURNING user_id", Long.class, email);
        jdbc.update("INSERT INTO student_profiles (user_id, declared_skills, personal_constraints) "
                + "VALUES (?, '[\"SQL\"]'::jsonb, ?::jsonb)", userId, constraintsJson);
        return userId;
    }

    private static String constraints(JdbcTemplate jdbc, long userId) {
        return jdbc.queryForObject("SELECT personal_constraints::text FROM student_profiles WHERE user_id = ?",
                String.class, userId);
    }
}
