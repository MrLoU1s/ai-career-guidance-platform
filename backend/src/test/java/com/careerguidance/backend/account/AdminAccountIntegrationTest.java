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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
    private static final Set<String> ACCOUNT_KEYS =
            Set.of("id", "email", "role", "active", "passwordSet", "consentedAt");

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
        bootstrap.run(null);
        mailpit.deleteAll();
    }

    // ===== access (Part 2, test 1) ============================================================================

    @Test
    void everyEndpointRefusesAStudentAndAnAnonymousCaller() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        String studentToken = signIn(STUDENT_EMAIL, STUDENT_PASSWORD);
        String create = createBody(NEW_ADDRESS, true);

        for (var request : List.of(
                get("/api/admin/accounts"),
                post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON).content(create),
                post("/api/admin/accounts/" + student.getId() + "/deactivate"),
                post("/api/admin/accounts/" + student.getId() + "/reactivate"))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        for (var request : List.of(
                get("/api/admin/accounts"),
                post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON).content(create),
                post("/api/admin/accounts/" + student.getId() + "/deactivate"),
                post("/api/admin/accounts/" + student.getId() + "/reactivate"))) {
            mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                    .andExpect(status().isForbidden());
        }
        assertThat(users.findByEmail(NEW_ADDRESS)).isEmpty();
        assertThat(users.findByEmail(STUDENT_EMAIL).orElseThrow().isActive()).isTrue();
    }

    // ===== create (tests 2 to 5) ==============================================================================

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void createMakesAStudentWhoChoosesAPasswordThroughTheEmailedLink(CapturedOutput output) throws Exception {
        MvcResult result = asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(" Wanjiru.Kamau@Strathmore.edu ", true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(NEW_ADDRESS))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordSet").value(false))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        Map<String, Object> keys = JsonPath.read(body, "$");
        assertThat(keys.keySet()).isEqualTo(ACCOUNT_KEYS);
        assertThat(body).doesNotContain("token").doesNotContain("set-password");

        Mailpit.Message message = mailpit.awaitMessages(1).getFirst();
        assertThat(message.to()).isEqualTo(NEW_ADDRESS);
        assertThat(message.subject()).isEqualTo("An account has been created for you");
        assertThat(message.text())
                .contains("has created an account for this address")
                .contains("choose Forgot password? on the sign-in page")
                .doesNotContain("http").doesNotContain("#token")
                .doesNotContain("If you did not ask to create an account");

        User created = users.findByEmail(NEW_ADDRESS).orElseThrow();
        assertThat(created.getRole().name()).isEqualTo("STUDENT");
        assertThat(created.getConsentedAt()).isNotNull();
        assertThat(created.hasPassword()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles WHERE user_id = ?", Integer.class,
                created.getId())).isZero();

        // Before a password is chosen the student cannot sign in (FR-01's generic 401).
        mvc.perform(login(NEW_ADDRESS, "anything at all")).andExpect(status().isUnauthorized());

        // Decision 134: the message carries no link and no code; the student asks for a code with "Forgot password?"
        mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + NEW_ADDRESS + "\"}")).andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(2).getFirst());
        String token = JsonPath.read(mvc.perform(post("/api/auth/code/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + NEW_ADDRESS + "\",\"purpose\":\"reset\",\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/auth/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"newPassword\":\"My first passw0rd!\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(login(NEW_ADDRESS, "My first passw0rd!")).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STUDENT"));

        assertThat(output.getAll()).doesNotContain(NEW_ADDRESS).doesNotContain(token).doesNotContain("code=" + code);
    }

    @Test
    void anAddressThatAlreadyHasAnAccountIsRefusedAndNothingIsSent() throws Exception {
        existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);

        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(STUDENT_EMAIL.toUpperCase(), true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].field").value("email"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, STUDENT_EMAIL))
                .isEqualTo(1);
        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(tokenRows()).isZero();
    }

    @Test
    void aMissingTickAndAMalformedAddressAreRefusedByFieldAndThereIsNoAllowlistOfDomains() throws Exception {
        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(NEW_ADDRESS, false)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("consentConfirmed"))
                .andExpect(jsonPath("$.errors[0].message").value("must be confirmed"));
        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + NEW_ADDRESS + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("consentConfirmed"));

        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody("not-an-address", true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));

        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(tokenRows()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT'", Integer.class)).isZero();

        // Decision 134: any domain, though the test configuration still names the old allowlist
        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody("someone@gmail.com", true))).andExpect(status().isCreated());
    }

    @Test
    void pastTheDailyLimitCreateIsRefusedAndStoresNothing() throws Exception {
        User other = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        assertThat(other.getId()).isNotNull();
        jdbc.update("DELETE FROM account_codes"); // codes other tests of this class asked for
        jdbc.update("INSERT INTO account_codes (address_hash, purpose, code_hash, created_at, expires_at, used_at) "
                + "SELECT md5(g::text), 'reset', md5(g::text), now() - interval '1 hour', now(), now() FROM generate_series(1, 80) g");

        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(NEW_ADDRESS, true)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail")
                        .value("The daily limit on account messages has been reached. Nothing was created."));

        assertThat(users.findByEmail(NEW_ADDRESS)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM account_codes", Integer.class)).isEqualTo(80);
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

        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate"))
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
    }

    @Test
    void reactivateRestoresSignInWithTheOldPasswordAndSendsNothing() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate")).andExpect(status().isOk());

        asAdmin(post("/api/admin/accounts/" + student.getId() + "/reactivate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        mvc.perform(login(STUDENT_EMAIL, STUDENT_PASSWORD)).andExpect(status().isOk());
        assertThat(mailpit.countAfterSettling()).isZero();
    }

    @Test
    void anAdministratorsAccountCannotBeDeactivatedOrReactivated() throws Exception {
        Long adminId = users.findByEmail(ADMIN_EMAIL).orElseThrow().getId();

        asAdmin(post("/api/admin/accounts/" + adminId + "/deactivate")).andExpect(status().isConflict());
        asAdmin(post("/api/admin/accounts/" + adminId + "/reactivate")).andExpect(status().isConflict());

        assertThat(users.findByEmail(ADMIN_EMAIL).orElseThrow().isActive()).isTrue();
        mvc.perform(login(ADMIN_EMAIL, ADMIN_PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void anUnknownIdIsNotFound() throws Exception {
        asAdmin(post("/api/admin/accounts/99999/deactivate")).andExpect(status().isNotFound());
        asAdmin(post("/api/admin/accounts/99999/reactivate")).andExpect(status().isNotFound());
    }

    @Test
    void repeatingAnOperationReturnsTheAccountUnchanged() throws Exception {
        User student = existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/reactivate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate")).andExpect(status().isOk());
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    }

    // ===== list (test 9) ======================================================================================

    @Test
    void theListIsNewestFirstCappedAtTwoHundredAndCarriesOnlyTheAllowedKeys() throws Exception {
        jdbc.update("INSERT INTO users (email, role, active, token_version, consented_at) "
                + "SELECT 'bulk' || g || '@strathmore.edu', 'STUDENT', true, 0, now() FROM generate_series(1, 205) g");

        MvcResult result = asAdmin(get("/api/admin/accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(206))
                .andExpect(jsonPath("$.students").value(205))
                .andExpect(jsonPath("$.shown").value(200))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        List<Integer> ids = JsonPath.read(body, "$.accounts[*].id");

        assertThat(ids).hasSize(200).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(ids.getFirst()).isEqualTo(206);
        for (int row = 0; row < 200; row++) {
            Map<String, Object> account = JsonPath.read(body, "$.accounts[" + row + "]");
            assertThat(account.keySet()).isEqualTo(ACCOUNT_KEYS);
        }
        assertThat(body).doesNotContain("password_hash").doesNotContain("passwordHash").doesNotContain("$2a$")
                .doesNotContain("tokenVersion");
    }

    @Test
    void theListStatesWhoHasNotYetChosenAPassword() throws Exception {
        existingStudent(STUDENT_EMAIL, STUDENT_PASSWORD);
        asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(NEW_ADDRESS, true))).andExpect(status().isCreated());

        asAdmin(get("/api/admin/accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.students").value(2))
                .andExpect(jsonPath("$.accounts[0].email").value(NEW_ADDRESS))
                .andExpect(jsonPath("$.accounts[0].passwordSet").value(false))
                .andExpect(jsonPath("$.accounts[1].email").value(STUDENT_EMAIL))
                .andExpect(jsonPath("$.accounts[1].passwordSet").value(true))
                .andExpect(jsonPath("$.accounts[2].role").value("ADMINISTRATOR"))
                .andExpect(jsonPath("$.accounts[2].consentedAt").doesNotExist());
    }

    // ===== no route makes an administrator (test 11) ==========================================================

    @Test
    void noRouteCreatesOrPromotesAnAdministrator() throws Exception {
        assertThat(administrators()).isEqualTo(1);

        // A role in the create body is not read: the row is a student.
        MvcResult created = asAdmin(post("/api/admin/accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + NEW_ADDRESS + "\",\"consentConfirmed\":true,\"role\":\"ADMINISTRATOR\"}"))
                .andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        assertThat(administrators()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ? AND role = 'ADMINISTRATOR'",
                Integer.class, NEW_ADDRESS)).isZero();

        // The same through public registration.
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Another Student\",\"email\":\"another.student@strathmore.edu\",\"consentAccepted\":true,"
                        + "\"role\":\"ADMINISTRATOR\"}"))
                .andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(2).getFirst());
        mvc.perform(post("/api/auth/code/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"another.student@strathmore.edu\",\"purpose\":\"register\",\"code\":\"" + code + "\","
                        + "\"name\":\"Another Student\",\"consentAccepted\":true,\"role\":\"ADMINISTRATOR\"}")).andExpect(status().isOk());
        assertThat(administrators()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email = 'another.student@strathmore.edu'",
                String.class)).isEqualTo("STUDENT");

        // The administrator's own address gets nothing from either public route.
        jdbc.update("UPDATE users SET email = 'admin@strathmore.edu' WHERE role = 'ADMINISTRATOR'");
        mailpit.awaitMessages(2); // the created account's and the registered student's, sent after their responses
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

    private static String createBody(String email, boolean consentConfirmed) {
        return "{\"email\":\"" + email + "\",\"consentConfirmed\":" + consentConfirmed + "}";
    }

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
