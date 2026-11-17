package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.Mailpit;
import com.careerguidance.backend.MailpitTestcontainersConfiguration;
import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The acceptance tests of FR-09 as narrowed by Decision 55 (Part 2 of
 * {@code administrator-screens-specification.md}), end to end: real HTTP through the security chain, real
 * PostgreSQL, and real SMTP into Mailpit.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ PostgresTestcontainersConfiguration.class, MailpitTestcontainersConfiguration.class })
class AdminAccountIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@test.local";
    private static final String ADMIN_PASSWORD = "Test-Fixture-Value-7!";
    private static final String NEW_ADDRESS = "wanjiru.kamau@strathmore.edu";
    private static final String STUDENT_EMAIL = "existing.student@strathmore.edu";
    private static final String STUDENT_PASSWORD = "a student password";

    /** The keys an account may carry in a response: nothing secret and nothing a student wrote (Part 2). */
    private static final Set<String> ACCOUNT_KEYS = Set.of("id", "email", "role", "active", "passwordSet", "consentedAt",
            "consentVersion", "consentCurrent", "createdAt");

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

    @Autowired
    private Mailpit mailpit;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE admin_actions RESTART IDENTITY");
        bootstrap.run(null);
        mailpit.deleteAll();
    }

    // ===== access (Part 2, test 1) ============================================================================

    @Test
    void everyEndpointRefusesAStudentAndAnAnonymousCaller() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        String studentToken = signIn(STUDENT_EMAIL, STUDENT_PASSWORD);

        List<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> requests = List.of(
                get("/api/admin/accounts"),
                post("/api/admin/accounts/" + student.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON),
                post("/api/admin/accounts/" + student.getId() + "/reactivate"));
        for (var request : requests) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        for (var request : requests) {
            mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)).andExpect(status().isForbidden());
        }
        assertThat(users.findByEmail(STUDENT_EMAIL).orElseThrow().isActive()).isTrue();
    }

    // ===== there is no way to create an account for someone (Decision 154) ====================================

    @Test
    void anAdministratorCannotCreateAnAccountForAnyone() throws Exception {
        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + NEW_ADDRESS + "\",\"consentConfirmed\":true}"))
                .andExpect(status().is4xxClientError());

        assertThat(users.findByEmail(NEW_ADDRESS)).isEmpty();
        assertThat(mailpit.countAfterSettling()).isZero();
    }

    // ===== deactivate and reactivate (tests 6 to 8, 10) =======================================================

    @Test
    void deactivateWithdrawsAccessAtOnceAndKeepsEveryRecord() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        jdbc.update("INSERT INTO student_profiles (user_id) VALUES (?)", student.getId());
        jdbc.update("INSERT INTO conversations (user_id, started_at) VALUES (?, now())", student.getId());
        String tokenIssuedBefore = signIn(STUDENT_EMAIL, STUDENT_PASSWORD);
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenIssuedBefore))
                .andExpect(status().isOk());

        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.email").value(STUDENT_EMAIL));

        mvc.perform(login(STUDENT_EMAIL, STUDENT_PASSWORD)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenIssuedBefore))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles WHERE user_id = ?", Integer.class,
                student.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations WHERE user_id = ?", Integer.class,
                student.getId())).isEqualTo(1);
        // Decision 154: the reason is kept, from a fixed list, and the record holds no address
        assertThat(jdbc.queryForObject("SELECT reason FROM admin_actions WHERE action = 'DEACTIVATE' AND target_id = ?",
                String.class, student.getId())).isEqualTo("ABUSE");
    }

    @Test
    void aDeactivationNeedsOneOfTheFixedReasonsAndNothingChangesWithout() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        String id = String.valueOf(student.getId());

        asAdmin(post("/api/admin/accounts/" + id + "/deactivate")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        asAdmin(post("/api/admin/accounts/" + id + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"because I felt like it\"}")).andExpect(status().isBadRequest());

        assertThat(users.findByEmail(STUDENT_EMAIL).orElseThrow().isActive()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_actions WHERE action = 'DEACTIVATE'", Integer.class)).isZero();
    }

    @Test
    void reactivateRestoresSignInWithTheOldPasswordAndSendsNothing() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isOk());

        asAdmin(post("/api/admin/accounts/" + student.getId() + "/reactivate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        mvc.perform(login(STUDENT_EMAIL, STUDENT_PASSWORD)).andExpect(status().isOk());
        assertThat(mailpit.countAfterSettling()).isZero();
    }

    @Test
    void anAdministratorsAccountCannotBeDeactivatedOrReactivated() throws Exception {
        Long adminId = users.findByEmail(ADMIN_EMAIL).orElseThrow().getId();

        asAdmin(post("/api/admin/accounts/" + adminId + "/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isConflict());
        asAdmin(post("/api/admin/accounts/" + adminId + "/reactivate")).andExpect(status().isConflict());

        assertThat(users.findByEmail(ADMIN_EMAIL).orElseThrow().isActive()).isTrue();
        mvc.perform(login(ADMIN_EMAIL, ADMIN_PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void anUnknownIdIsNotFound() throws Exception {
        asAdmin(post("/api/admin/accounts/99999/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isNotFound());
        asAdmin(post("/api/admin/accounts/99999/reactivate")).andExpect(status().isNotFound());
    }

    @Test
    void repeatingAnOperationReturnsTheAccountUnchanged() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/reactivate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isOk());
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    }

    // ===== list: paging, search, filters, the support facts ===================================================

    @Test
    void theListIsNewestFirstPagedAndCarriesOnlyTheAllowedKeys() throws Exception {
        jdbc.update("INSERT INTO users (email, role, active, token_version, consented_at) "
                + "SELECT 'bulk' || g || '@strathmore.edu', 'STUDENT', true, 0, now() FROM generate_series(1, 120) g");

        MvcResult result = asAdmin(get("/api/admin/accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(121))
                .andExpect(jsonPath("$.students").value(120))
                .andExpect(jsonPath("$.matching").value(121))
                .andExpect(jsonPath("$.shown").value(50))
                .andExpect(jsonPath("$.page").value(0))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        List<Integer> ids = JsonPath.read(body, "$.accounts[*].id");

        assertThat(ids).hasSize(50).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(ids.getFirst()).isEqualTo(121);
        for (int row = 0; row < 50; row++) {
            Map<String, Object> account = JsonPath.read(body, "$.accounts[" + row + "]");
            assertThat(account.keySet()).isEqualTo(ACCOUNT_KEYS);
        }
        assertThat(body).doesNotContain("password_hash").doesNotContain("passwordHash").doesNotContain("$2a$")
                .doesNotContain("tokenVersion");

        asAdmin(get("/api/admin/accounts?page=2&size=50")).andExpect(status().isOk())
                .andExpect(jsonPath("$.shown").value(21)).andExpect(jsonPath("$.page").value(2));
        // an oversized page is cut to the most one page may hold
        asAdmin(get("/api/admin/accounts?size=5000")).andExpect(status().isOk()).andExpect(jsonPath("$.pageSize").value(100));
    }

    @Test
    void theListCanBeSearchedByAddressAndNarrowedByState() throws Exception {
        existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        User waiting = users.save(User.newStudent(NEW_ADDRESS, Instant.now()));
        User off = existingStudent("switched.off@strathmore.edu", STUDENT_PASSWORD);
        off.deactivate();
        users.save(off);

        asAdmin(get("/api/admin/accounts?q=WANJIRU")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(1)).andExpect(jsonPath("$.accounts[0].email").value(NEW_ADDRESS))
                .andExpect(jsonPath("$.accounts[0].passwordSet").value(false));
        asAdmin(get("/api/admin/accounts?state=waiting")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(1)).andExpect(jsonPath("$.accounts[0].id").value(waiting.getId()));
        asAdmin(get("/api/admin/accounts?state=deactivated")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(1)).andExpect(jsonPath("$.accounts[0].email").value("switched.off@strathmore.edu"));
        asAdmin(get("/api/admin/accounts?state=active")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(1)).andExpect(jsonPath("$.accounts[0].email").value(STUDENT_EMAIL));
        // a search is text, not a pattern: a percent sign or an underscore finds only itself
        asAdmin(get("/api/admin/accounts?q=%25")).andExpect(status().isOk()).andExpect(jsonPath("$.matching").value(0));
        asAdmin(get("/api/admin/accounts?q=_")).andExpect(status().isOk()).andExpect(jsonPath("$.matching").value(0));
    }

    @Test
    void theListStatesWhoseConsentIsOutOfDateAndLeavesOutAStudentWhoseDeletionIsWaiting() throws Exception {
        User current = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        User older = existingStudent("older.consent@strathmore.edu", STUDENT_PASSWORD);
        jdbc.update("UPDATE users SET consent_version = 3 WHERE user_id = ?", older.getId());
        User leaving = existingStudent("leaving@strathmore.edu", STUDENT_PASSWORD);
        jdbc.update("UPDATE users SET deletion_due_at = now() + interval '5 days' WHERE user_id = ?", leaving.getId());

        MvcResult result = asAdmin(get("/api/admin/accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.students").value(3))
                .andExpect(jsonPath("$.shown").value(3))
                .andExpect(jsonPath("$.pendingDeletion").value(1))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("leaving@strathmore.edu");
        List<Boolean> currentOnes = JsonPath.read(body, "$.accounts[?(@.email=='" + STUDENT_EMAIL + "')].consentCurrent");
        List<Boolean> olderOnes = JsonPath.read(body, "$.accounts[?(@.email=='older.consent@strathmore.edu')].consentCurrent");
        List<Integer> olderVersions = JsonPath.read(body, "$.accounts[?(@.email=='older.consent@strathmore.edu')].consentVersion");
        assertThat(currentOnes).containsExactly(true);
        assertThat(olderOnes).containsExactly(false);
        assertThat(olderVersions).containsExactly(3);
        assertThat(current.getId()).isNotNull();
    }

    // ===== no route makes an administrator (test 11) ==========================================================

    @Test
    void noRouteCreatesOrPromotesAnAdministrator() throws Exception {
        assertThat(administrators()).isEqualTo(1);

        // A role in a public registration is not read: the row is a student.
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Another Student\",\"email\":\"another.student@strathmore.edu\",\"consentAccepted\":true,"
                        + "\"role\":\"ADMINISTRATOR\"}"))
                .andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(1).getFirst());
        mvc.perform(post("/api/auth/code/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"another.student@strathmore.edu\",\"purpose\":\"register\",\"code\":\"" + code + "\","
                        + "\"name\":\"Another Student\",\"consentAccepted\":true,\"role\":\"ADMINISTRATOR\"}")).andExpect(status().isOk());
        assertThat(administrators()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email = 'another.student@strathmore.edu'",
                String.class)).isEqualTo("STUDENT");
        // the student who signed themselves up agreed themselves, at the current statement
        assertThat(jdbc.queryForObject("SELECT consent_version FROM users WHERE email = 'another.student@strathmore.edu'",
                Integer.class)).isEqualTo(User.CONSENT_VERSION);

        // The administrator's own address gets nothing from either public route.
        jdbc.update("UPDATE users SET email = 'admin@strathmore.edu' WHERE role = 'ADMINISTRATOR'");
        mailpit.deleteAll();
        int tokensBefore = tokenRows() + jdbc.queryForObject("SELECT count(*) FROM account_codes", Integer.class);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Admin\",\"email\":\"admin@strathmore.edu\",\"consentAccepted\":true}"))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"admin@strathmore.edu\"}"))
                .andExpect(status().isAccepted());
        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(tokenRows() + jdbc.queryForObject("SELECT count(*) FROM account_codes", Integer.class)).isEqualTo(tokensBefore);
        assertThat(administrators()).isEqualTo(1);
    }

    // ===== helpers ============================================================================================

    private int administrators() {
        return jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMINISTRATOR'", Integer.class);
    }

    private int tokenRows() {
        return jdbc.queryForObject("SELECT count(*) FROM password_tokens", Integer.class);
    }

    private User existingStudent(String email, String password) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(password));
        return users.save(student);
    }

    private static final String REASON = "{\"reason\":\"ABUSE\"}";

    private ResultActions asAdmin(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + signIn(ADMIN_EMAIL, ADMIN_PASSWORD)));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(String email,
            String password) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private String signIn(String email, String password) throws Exception {
        MvcResult result = mvc.perform(login(email, password)).andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }
}
