package com.careerguidance.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.password.PasswordToken;
import com.careerguidance.backend.password.PasswordTokenRepository;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * The schema as Flyway builds it on the deployment's own database image, and the entities
 * mapped against it. Hibernate runs with {@code ddl-auto: validate}, so the context starting
 * at all is the first assertion: every entity matches its table.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class PersistenceIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private StudentProfileRepository profiles;

    @Autowired
    private PasswordTokenRepository tokens;

    @BeforeEach
    void emptyTables() {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
    }

    @Test
    void migrationsCreateTheTablesAndKeepPgvector() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name",
                String.class);
        assertThat(tables).contains("users", "student_profiles", "password_tokens");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_extension WHERE extname = 'vector'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void newStudentHasNoPasswordVersionZeroAndRecordedConsent() {
        Instant consent = Instant.now().truncatedTo(ChronoUnit.MICROS);
        User saved = users.save(User.newStudent("  Wanjiru.Kamau@Strathmore.edu ", consent));

        User found = users.findByEmail("wanjiru.kamau@strathmore.edu").orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getRole()).isEqualTo(Role.STUDENT);
        assertThat(found.hasPassword()).isFalse();
        assertThat(found.isActive()).isTrue();
        assertThat(found.getTokenVersion()).isZero();
        assertThat(found.getConsentedAt()).isEqualTo(consent);
    }

    @Test
    void emailIsUniqueRegardlessOfCase() {
        users.save(User.newStudent("amara@strathmore.edu", Instant.now()));
        assertThatThrownBy(() -> users.saveAndFlush(User.newStudent("AMARA@strathmore.edu", Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** FR-11 rule 10, FR-12 rule 8: a constraint violation must not carry the address or hash into the log. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void constraintViolationsDoNotLogTheOffendingValue(CapturedOutput output) {
        users.save(User.newStudent("leak-check@strathmore.edu", Instant.now()));
        Throwable duplicateUser = catchThrowable(
                () -> users.saveAndFlush(User.newStudent("leak-check@strathmore.edu", Instant.now())));

        User user = users.findByEmail("leak-check@strathmore.edu").orElseThrow();
        Instant now = Instant.now();
        String hash = "c".repeat(64);
        tokens.saveAndFlush(new PasswordToken(user.getId(), hash, now, now.plusSeconds(1800)));
        Throwable duplicateHash = catchThrowable(
                () -> tokens.saveAndFlush(new PasswordToken(user.getId(), hash, now, now.plusSeconds(1800))));

        assertThat(duplicateUser).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(duplicateHash).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(output.getAll()).doesNotContain("leak-check@strathmore.edu").doesNotContain(hash);
        assertThat(duplicateUser).hasStackTraceContaining("uk_users_email")
                .satisfies(t -> assertThat(stackTraceOf(t)).doesNotContain("leak-check@strathmore.edu"));
        assertThat(stackTraceOf(duplicateHash)).doesNotContain(hash);
    }

    private static String stackTraceOf(Throwable t) {
        java.io.StringWriter out = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(out));
        return out.toString();
    }

    @Test
    void databaseRejectsAnAddressThatWasNotNormalised() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (email, role) VALUES ('Mixed@Case.edu', 'STUDENT')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseRejectsAnUnknownRole() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (email, role) VALUES ('x@strathmore.edu', 'ADVISOR')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void changingThePasswordIncrementsTheTokenVersion() {
        User user = users.save(User.newStudent("otieno@strathmore.edu", Instant.now()));
        user.changePassword("{bcrypt}not-a-real-hash");
        users.save(user);

        User found = users.findById(user.getId()).orElseThrow();
        assertThat(found.getTokenVersion()).isEqualTo(1);
        assertThat(found.hasPassword()).isTrue();
    }

    @Test
    void profileListsRoundTripThroughJsonb() {
        User user = users.save(User.newStudent("njeri@strathmore.edu", Instant.now()));
        StudentProfile profile = new StudentProfile(user.getId());
        profile.replaceWith(List.of("SQL", "Data visualisation"), List.of("Public health"),
                new CourseHistory("BSc Informatics and Computer Science", List.of("Database Systems")),
                List.of("Prefer to stay in Nairobi"));
        profiles.save(profile);

        StudentProfile found = profiles.findByUserId(user.getId()).orElseThrow();
        assertThat(found.getDeclaredSkills()).containsExactly("SQL", "Data visualisation");
        assertThat(found.getInterests()).containsExactly("Public health");
        assertThat(found.getCourseHistory().programme()).isEqualTo("BSc Informatics and Computer Science");
        assertThat(found.getCourseHistory().courses()).containsExactly("Database Systems");
        assertThat(found.getPersonalConstraints()).containsExactly("Prefer to stay in Nairobi");
        assertThat(jdbc.queryForObject(
                "SELECT jsonb_typeof(declared_skills) FROM student_profiles WHERE user_id = ?", String.class,
                user.getId())).isEqualTo("array");
    }

    @Test
    void aStudentHasAtMostOneProfile() {
        User user = users.save(User.newStudent("kiprop@strathmore.edu", Instant.now()));
        profiles.saveAndFlush(new StudentProfile(user.getId()));
        assertThatThrownBy(() -> profiles.saveAndFlush(new StudentProfile(user.getId())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void tokenHashIsUnique() {
        User user = users.save(User.newStudent("achieng@strathmore.edu", Instant.now()));
        Instant now = Instant.now();
        String hash = "a".repeat(64);
        tokens.saveAndFlush(new PasswordToken(user.getId(), hash, now, now.plusSeconds(1800)));
        assertThatThrownBy(() -> tokens.saveAndFlush(
                new PasswordToken(user.getId(), hash, now, now.plusSeconds(1800))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** DR-08 / FR-10: deleting an account leaves none of its personal records behind. */
    @Test
    void deletingAUserDeletesItsProfileAndTokens() {
        User user = users.save(User.newStudent("mutua@strathmore.edu", Instant.now()));
        profiles.save(new StudentProfile(user.getId()));
        Instant now = Instant.now();
        tokens.save(new PasswordToken(user.getId(), "b".repeat(64), now, now.plusSeconds(1800)));

        jdbc.update("DELETE FROM users WHERE user_id = ?", user.getId());

        assertThat(profiles.findByUserId(user.getId())).isEmpty();
        assertThat(tokens.findByTokenHash("b".repeat(64))).isEmpty();
    }
}
