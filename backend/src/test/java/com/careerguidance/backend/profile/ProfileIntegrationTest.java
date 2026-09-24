package com.careerguidance.backend.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * FR-02's acceptance tests (Chapter 4 §4.2.1; working spec G-f point 10) through the real security
 * filter chain and a real PostgreSQL: "caps enforced per field; no grade field exists anywhere in the
 * profile", a partial profile always saves, and an invalid entry is flagged by field with nothing saved.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class ProfileIntegrationTest {

    private static final String FULL_PROFILE = """
            {"declaredSkills": ["SQL", "Data visualisation"],
             "interests": ["Public health"],
             "courseHistory": {"programme": "BSc Informatics and Computer Science",
                               "courses": ["Database Systems", "Statistics"]},
             "personalConstraints": ["Prefer to stay in Nairobi"]}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AdministratorBootstrap bootstrap;

    private String amara;

    @BeforeEach
    void freshAccounts() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
    }

    // --- a partial profile always saves -----------------------------------------------------------------

    @Test
    void anEmptyProfileSaves() throws Exception {
        save(amara, "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.declaredSkills").isEmpty())
                .andExpect(jsonPath("$.courseHistory.programme").doesNotExist());
    }

    @Test
    void anySubsetOfGroupsSaves() throws Exception {
        save(amara, "{\"declaredSkills\": [\"Python\"]}").andExpect(status().isOk());
        save(amara, "{\"courseHistory\": {\"programme\": \"BCom\"}}").andExpect(status().isOk());
        save(amara, "{\"personalConstraints\": [\"Evening study only\"]}").andExpect(status().isOk());
    }

    @Test
    void aFullProfileRoundTripsAndTheNextSaveReplacesIt() throws Exception {
        save(amara, FULL_PROFILE).andExpect(status().isOk());

        view(amara)
                .andExpect(jsonPath("$.declaredSkills[0]").value("SQL"))
                .andExpect(jsonPath("$.declaredSkills[1]").value("Data visualisation"))
                .andExpect(jsonPath("$.interests[0]").value("Public health"))
                .andExpect(jsonPath("$.courseHistory.programme").value("BSc Informatics and Computer Science"))
                .andExpect(jsonPath("$.courseHistory.courses.length()").value(2))
                .andExpect(jsonPath("$.personalConstraints[0]").value("Prefer to stay in Nairobi"));

        save(amara, "{\"declaredSkills\": [\"Excel\"]}").andExpect(status().isOk());
        view(amara)
                .andExpect(jsonPath("$.declaredSkills.length()").value(1))
                .andExpect(jsonPath("$.interests").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles", Integer.class)).isEqualTo(1);
    }

    @Test
    void surroundingSpacesAreNotPartOfAnEntryAndABlankProgrammeMeansNone() throws Exception {
        save(amara, "{\"declaredSkills\": [\"  SQL  \"], \"courseHistory\": {\"programme\": \"   \"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.declaredSkills[0]").value("SQL"))
                .andExpect(jsonPath("$.courseHistory.programme").doesNotExist());
    }

    // --- caps enforced per field, nothing saved on failure -------------------------------------------------

    @Test
    void eachListEnforcesItsCount() throws Exception {
        assertRejected(list("declaredSkills", ProfileLimits.MAX_SKILLS + 1, "Skill"), "declaredSkills");
        assertRejected(list("interests", ProfileLimits.MAX_INTERESTS + 1, "Interest"), "interests");
        assertRejected(list("personalConstraints", ProfileLimits.MAX_CONSTRAINTS + 1, "Constraint"),
                "personalConstraints");
        assertRejected("{\"courseHistory\": {\"courses\": " + json(names(ProfileLimits.MAX_COURSES + 1, "Course"))
                + "}}", "courseHistory.courses");
    }

    @Test
    void eachListAcceptsExactlyItsCount() throws Exception {
        save(amara, list("declaredSkills", ProfileLimits.MAX_SKILLS, "Skill")).andExpect(status().isOk());
        save(amara, list("interests", ProfileLimits.MAX_INTERESTS, "Interest")).andExpect(status().isOk());
        save(amara, list("personalConstraints", ProfileLimits.MAX_CONSTRAINTS, "Constraint"))
                .andExpect(status().isOk());
    }

    @Test
    void eachEntryEnforcesItsLength() throws Exception {
        assertRejected(one("declaredSkills", "x".repeat(ProfileLimits.MAX_SKILL_LENGTH + 1)), "declaredSkills[0]");
        assertRejected(one("interests", "x".repeat(ProfileLimits.MAX_INTEREST_LENGTH + 1)), "interests[0]");
        assertRejected(one("personalConstraints", "x".repeat(ProfileLimits.MAX_CONSTRAINT_LENGTH + 1)),
                "personalConstraints[0]");
        assertRejected("{\"courseHistory\": {\"programme\": \"" + "x".repeat(ProfileLimits.MAX_PROGRAMME_LENGTH + 1)
                + "\"}}", "courseHistory.programme");
        assertRejected("{\"courseHistory\": {\"courses\": [\"" + "x".repeat(ProfileLimits.MAX_COURSE_LENGTH + 1)
                + "\"]}}", "courseHistory.courses[0]");
    }

    @Test
    void anEntryAtExactlyItsLengthIsAccepted() throws Exception {
        save(amara, one("declaredSkills", "x".repeat(ProfileLimits.MAX_SKILL_LENGTH))).andExpect(status().isOk());
    }

    @Test
    void emptyAndNullEntriesAreRejected() throws Exception {
        assertRejected("{\"declaredSkills\": [\"SQL\", \"   \"]}", "declaredSkills[1]");
        assertRejected("{\"interests\": [null]}", "interests[0]");
        assertRejected("{\"courseHistory\": {\"courses\": [\"\"]}}", "courseHistory.courses[0]");
    }

    @Test
    void severalInvalidFieldsAreReportedTogether() throws Exception {
        save(amara, FULL_PROFILE).andExpect(status().isOk());
        String body = "{\"declaredSkills\": [\"\"], \"interests\": [\"" + "x".repeat(41) + "\"]}";

        save(amara, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'declaredSkills[0]')].message").value("must not be empty"))
                .andExpect(jsonPath("$.errors[?(@.field == 'interests[0]')].message").value("at most 40 characters"));
        view(amara).andExpect(jsonPath("$.declaredSkills[0]").value("SQL"));
    }

    // --- no grade field anywhere ------------------------------------------------------------------------

    @Test
    void noGradeFieldExistsAnywhereInTheProfile() throws Exception {
        save(amara, "{\"declaredSkills\": [\"SQL\"], \"grades\": {\"Database Systems\": \"A\"}, "
                + "\"courseHistory\": {\"programme\": \"BCom\", \"marks\": [72, 68]}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.courseHistory.length()").value(2))
                .andExpect(jsonPath("$.grades").doesNotExist())
                .andExpect(jsonPath("$.courseHistory.marks").doesNotExist());

        String stored = jdbc.queryForObject(
                "SELECT row_to_json(p)::text FROM student_profiles p", String.class);
        assertThat(stored).doesNotContainIgnoringCase("grade").doesNotContainIgnoringCase("mark")
                .doesNotContain("72");
        List<String> columns = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'student_profiles'", String.class);
        assertThat(columns).noneMatch(c -> c.contains("grade") || c.contains("mark") || c.contains("score"));
    }

    // --- the profile is always the caller's own, and students only ---------------------------------------

    @Test
    void aStudentSeesOnlyTheirOwnProfile() throws Exception {
        save(amara, FULL_PROFILE).andExpect(status().isOk());
        String otieno = studentToken("otieno@strathmore.edu");

        view(otieno).andExpect(jsonPath("$.declaredSkills").isEmpty());
        save(otieno, "{\"declaredSkills\": [\"Accounting\"]}").andExpect(status().isOk());
        view(amara).andExpect(jsonPath("$.declaredSkills[0]").value("SQL"));
    }

    @Test
    void anAdministratorCannotSaveAProfile() throws Exception {
        String admin = token("admin@test.local", "test-admin-password");
        save(admin, FULL_PROFILE).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles", Integer.class)).isZero();
    }

    @Test
    void savingWithoutATokenIsRejected() throws Exception {
        mvc.perform(put("/api/profile").contentType(MediaType.APPLICATION_JSON).content(FULL_PROFILE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theCapsWorstCaseStaysInsideTheSharedBudget() {
        assertThat(ProfileLimits.WORST_CASE_CHARACTERS).isEqualTo(940).isLessThan(80 + 400 + 300 + 200);
    }

    // --- helpers ------------------------------------------------------------------------------------------

    private void assertRejected(String body, String field) throws Exception {
        String before = jdbc.queryForObject(
                "SELECT coalesce((SELECT row_to_json(p)::text FROM student_profiles p), 'none')", String.class);
        save(amara, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("One or more fields are invalid."))
                .andExpect(jsonPath("$.errors[?(@.field == '" + field + "')]").exists());
        String after = jdbc.queryForObject(
                "SELECT coalesce((SELECT row_to_json(p)::text FROM student_profiles p), 'none')", String.class);
        assertThat(after).as("nothing saved after rejecting " + field).isEqualTo(before);
    }

    private ResultActions save(String token, String body) throws Exception {
        return mvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions view(String token) throws Exception {
        return mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    private String studentToken(String email) throws Exception {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        return token(email, "student-password");
    }

    private String token(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private static List<String> names(int count, String prefix) {
        return java.util.stream.IntStream.rangeClosed(1, count).mapToObj(i -> prefix + " " + i).toList();
    }

    private static String json(List<String> values) {
        return values.stream().map(v -> "\"" + v + "\"").collect(java.util.stream.Collectors.joining(",", "[", "]"));
    }

    private static String list(String field, int count, String prefix) {
        return "{\"" + field + "\": " + json(names(count, prefix)) + "}";
    }

    private static String one(String field, String value) {
        return "{\"" + field + "\": [\"" + value + "\"]}";
    }
}
