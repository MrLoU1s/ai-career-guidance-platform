package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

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
import org.springframework.test.web.servlet.MvcResult;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Decision 153 as a server that has switched the two dangerous things off ({@code app.admin.purge-enabled=false} and
 * {@code app.account.sign-up-open=false}): the purge is refused and the screen is told so, sign-up is paused with one plain answer, an
 * administrator's token is short whatever "Keep me signed in" says, and every administrator action leaves a row that holds no address and
 * outlives the student it names. The rest of the suite runs with the purge on (test application.properties).
 */
@SpringBootTest(properties = { "app.admin.purge-enabled=false", "app.account.sign-up-open=false" })
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class AdminHardeningIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@test.local";
    private static final String ADMIN_PASSWORD = "Test-Fixture-Value-7!";
    private static final String PASSWORD = "a student password";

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

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE admin_actions RESTART IDENTITY");
        jdbc.execute("TRUNCATE account_codes");
        bootstrap.run(null);
    }

    @Test
    void thePurgeIsRefusedAndTheAccountListSaysSo() throws Exception {
        User student = student("one@strathmore.edu");
        String token = adminToken(true);

        mvc.perform(get("/api/admin/accounts").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purgeEnabled").value(false))
                .andExpect(jsonPath("$.students").value(1));
        mvc.perform(post("/api/admin/students/purge").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedCount\":1}"))
                .andExpect(status().isForbidden());

        assertThat(users.findById(student.getId())).isPresent();
        assertThat(rows("PURGE_STUDENTS")).isEmpty();
    }

    @Test
    void anAdministratorsTokenIsShortEvenWhenKeepSignedInIsTicked() throws Exception {
        Instant kept = Instant.parse(expiresAt(true));
        Instant plain = Instant.parse(expiresAt(false));

        assertThat(Duration.between(Instant.now(), kept)).isLessThanOrEqualTo(Duration.ofMinutes(31));
        assertThat(Duration.between(Instant.now(), plain)).isLessThanOrEqualTo(Duration.ofMinutes(31));
    }

    @Test
    void aStudentsTokenIsStillLongWhenKeepSignedInIsTicked() throws Exception {
        student("long@strathmore.edu");
        String body = login("long@strathmore.edu", PASSWORD, true);

        Instant kept = Instant.parse(JsonPath.read(body, "$.expiresAt"));
        assertThat(Duration.between(Instant.now(), kept)).isGreaterThan(Duration.ofDays(6));
    }

    @Test
    void everyAdministratorActionLeavesARowWithNoAddressAndTheRowOutlivesTheStudent() throws Exception {
        User one = student("two@strathmore.edu");
        User other = student("three@strathmore.edu");
        String token = adminToken(false);

        mvc.perform(post("/api/admin/accounts/" + one.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"TEST\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/accounts/" + one.getId() + "/reactivate").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/personal-data/lookup").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"three@strathmore.edu\"}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/admin/students/" + other.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());

        List<Map<String, Object>> all = jdbc.queryForList("SELECT admin_id, action, target_id FROM admin_actions WHERE action <> 'ADMIN_SIGN_IN' ORDER BY id");
        assertThat(all).extracting(row -> row.get("action"))
                .containsExactly("DEACTIVATE", "REACTIVATE", "LOOK_UP", "DELETE_STUDENT");
        Long adminId = users.findByEmail(ADMIN_EMAIL).orElseThrow().getId();
        assertThat(all).allSatisfy(row -> assertThat(row.get("admin_id")).isEqualTo(adminId));
        // the deleted student is gone, the record of it stays, and the table has no text column that could hold an address
        assertThat(users.findById(other.getId())).isEmpty();
        assertThat(rows("DELETE_STUDENT")).hasSize(1);
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'admin_actions'", String.class))
                .containsExactlyInAnyOrder("id", "admin_id", "action", "target_id", "count", "created_at", "reason", "outcome");
    }

    @Test
    void anActionThatIsRefusedLeavesNoRow() throws Exception {
        String token = adminToken(false);

        mvc.perform(post("/api/admin/accounts/9999/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"TEST\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound());

        assertThat(rows("DEACTIVATE")).isEmpty();
    }

    @Test
    void signUpIsPausedWithOnePlainAnswerWhileSigningInAndRecoveryGoOn() throws Exception {
        User existing = student("existing@strathmore.edu");

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"New Person\",\"email\":\"new.person@gmail.com\",\"consentAccepted\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(SignUpPausedException.MESSAGE));
        mvc.perform(post("/api/auth/code/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"new.person@gmail.com\",\"purpose\":\"register\",\"code\":\"123456\",\"name\":\"New\",\"consentAccepted\":true}"))
                .andExpect(status().isServiceUnavailable());
        // the same answer for an address that has an account, so the pause reveals nothing about it
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Existing\",\"email\":\"" + existing.getEmail() + "\",\"consentAccepted\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(SignUpPausedException.MESSAGE));

        // a student who has an account signs in, and may ask for a recovery code
        login(existing.getEmail(), PASSWORD, false);
        mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + existing.getEmail() + "\"}"))
                .andExpect(status().isAccepted());
        assertThat(users.findByEmail("new.person@gmail.com")).isEmpty();
    }

    // ===== helpers ===========================================================================================

    private List<Map<String, Object>> rows(String action) {
        return jdbc.queryForList("SELECT * FROM admin_actions WHERE action = ?", action);
    }

    private User student(String email) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        return users.save(student);
    }

    private String login(String email, String password, boolean keep) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"keepSignedIn\":" + keep + "}"))
                .andExpect(status().isOk()).andReturn();
        return result.getResponse().getContentAsString();
    }

    private String adminToken(boolean keep) throws Exception {
        return JsonPath.read(login(ADMIN_EMAIL, ADMIN_PASSWORD, keep), "$.accessToken");
    }

    private String expiresAt(boolean keep) throws Exception {
        return JsonPath.read(login(ADMIN_EMAIL, ADMIN_PASSWORD, keep), "$.expiresAt");
    }
}
