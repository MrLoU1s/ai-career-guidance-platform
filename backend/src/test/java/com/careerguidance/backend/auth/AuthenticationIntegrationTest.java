package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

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
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * FR-01's acceptance tests and NFR-05's access-control checks, through the real security filter chain
 * and a real PostgreSQL. Tokens are the application's own, never mocked.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class AuthenticationIntegrationTest {

    private static final String STUDENT_EMAIL = "wanjiru.kamau@strathmore.edu";
    private static final String STUDENT_PASSWORD = "correct horse battery";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private AdministratorBootstrap bootstrap;

    private User student;

    @BeforeEach
    void freshAccounts() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        student = User.newStudent(STUDENT_EMAIL, Instant.now());
        student.changePassword(passwordEncoder.encode(STUDENT_PASSWORD));
        student = users.save(student);
    }

    // --- acceptance test 1: valid credentials open a student-only endpoint ---------------------------

    @Test
    void studentSignsInAndTheTokenOpensTheProfile() throws Exception {
        String token = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.declaredSkills").isArray())
                .andExpect(jsonPath("$.courseHistory.programme").doesNotExist());
    }

    @Test
    void signInResponseCarriesExactlyTheSpecifiedFields() throws Exception {
        mvc.perform(login(" Wanjiru.Kamau@STRATHMORE.edu ", STUDENT_PASSWORD, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.expiresAt").isString())
                .andExpect(jsonPath("$.length()").value(4));
    }

    // --- acceptance tests 2 and 3: one indistinguishable failure --------------------------------------

    @Test
    void wrongPasswordUnknownEmailDeactivatedAndPasswordlessAllLookIdentical() throws Exception {
        String wrongPassword = failedSignInBody(STUDENT_EMAIL, "not the password");
        String unknownEmail = failedSignInBody("nobody@strathmore.edu", STUDENT_PASSWORD);

        users.save(User.newStudent("unfinished@strathmore.edu", Instant.now()));
        String noPasswordYet = failedSignInBody("unfinished@strathmore.edu", STUDENT_PASSWORD);

        jdbc.update("UPDATE users SET active = false WHERE user_id = ?", student.getId());
        String deactivated = failedSignInBody(STUDENT_EMAIL, STUDENT_PASSWORD);

        assertThat(wrongPassword).contains("Email or password is incorrect.");
        assertThat(unknownEmail).isEqualTo(wrongPassword);
        assertThat(noPasswordYet).isEqualTo(wrongPassword);
        assertThat(deactivated).isEqualTo(wrongPassword);
    }

    @Test
    void malformedSignInNamesTheFields() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'email')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'password')]").exists());
    }

    // --- acceptance test 4: missing, tampered and expired tokens --------------------------------------

    @Test
    void missingTokenIsRejectedWith401() throws Exception {
        mvc.perform(get("/api/profile"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    /** No untraced discovery pointer (RFC 9728) and no decoder internals in the challenge. */
    @Test
    void invalidTokenChallengeCarriesOnlyTheRfc6750ErrorCode() throws Exception {
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.detail").value("A valid sign-in is required."));
    }

    @Test
    void tamperedTokenIsRejectedWith401() throws Exception {
        String token = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        String[] parts = token.split("\\.");
        // Keep the signature, change the payload: claim to be the administrator.
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + student.getId() + "\",\"role\":\"ADMINISTRATOR\",\"ver\":0,\"exp\":4102444800}")
                        .getBytes());
        String forged = parts[0] + "." + forgedPayload + "." + parts[2];

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIsRejectedWith401() throws Exception {
        Instant issued = Instant.now().minus(3, ChronoUnit.HOURS);
        String expired = mint(student.getId(), Role.STUDENT, 0, issued, issued.plus(2, ChronoUnit.HOURS));

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized());
    }

    // --- acceptance test 5: the wrong role, which proves method security is enforced ----------------

    @Test
    void administratorTokenOnTheStudentProfileIsForbidden() throws Exception {
        String adminToken = signIn("admin@test.local", "Test-Fixture-Value-7!", false);

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("You do not have access to this resource."));
    }

    // --- acceptance test 6: revocation takes effect on the next request -------------------------------

    @Test
    void aTokenIssuedBeforeAPasswordChangeStopsWorking() throws Exception {
        String token = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        User reloaded = users.findById(student.getId()).orElseThrow();
        reloaded.changePassword(passwordEncoder.encode("a brand new password"));
        users.save(reloaded);

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aTokenHeldByAnAccountDeactivatedAfterIssueStopsWorking() throws Exception {
        String token = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        jdbc.update("UPDATE users SET active = false WHERE user_id = ?", student.getId());

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aTokenForADeletedAccountStopsWorking() throws Exception {
        String token = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        jdbc.update("DELETE FROM users WHERE user_id = ?", student.getId());

        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    // --- Decision 100(b): sign out of all devices -------------------------------------------------------

    @Test
    void signingOutEverywhereEndsEveryTokenAtOnceIncludingThisOne() throws Exception {
        String laptop = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, true);
        String phone = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + phone)).andExpect(status().isOk());

        mvc.perform(post("/api/account/sign-out-everywhere").header(HttpHeaders.AUTHORIZATION, "Bearer " + laptop))
                .andExpect(status().isNoContent());

        for (String token : new String[] { laptop, phone }) {
            mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isUnauthorized());
        }
        // The password is unchanged, so signing in again works and opens the profile.
        String again = signIn(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + again)).andExpect(status().isOk());
    }

    @Test
    void signingOutEverywhereNeedsASignIn() throws Exception {
        mvc.perform(post("/api/account/sign-out-everywhere")).andExpect(status().isUnauthorized());
    }

    // --- acceptance test 7: "Keep me signed in" --------------------------------------------------------

    @Test
    void keepSignedInIssuesALongerLivedToken() throws Exception {
        Instant normal = Instant.parse(JsonPath.read(signInBody(STUDENT_EMAIL, STUDENT_PASSWORD, false), "$.expiresAt"));
        Instant kept = Instant.parse(JsonPath.read(signInBody(STUDENT_EMAIL, STUDENT_PASSWORD, true), "$.expiresAt"));

        assertThat(kept).isAfter(normal.plus(1, ChronoUnit.DAYS));
        assertThat(normal).isBefore(Instant.now().plus(2, ChronoUnit.HOURS).plusSeconds(5));
    }

    // --- acceptance test 8: nothing secret in responses or logs ---------------------------------------

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void noHashInAnyResponseAndNoPasswordOrTokenInTheLog(CapturedOutput output) throws Exception {
        String body = signInBody(STUDENT_EMAIL, STUDENT_PASSWORD, false);
        String token = JsonPath.read(body, "$.accessToken");
        failedSignInBody(STUDENT_EMAIL, "an incorrect password");

        assertThat(body).doesNotContain("bcrypt").doesNotContain("$2a$");
        assertThat(output.getAll())
                .doesNotContain(STUDENT_PASSWORD)
                .doesNotContain("an incorrect password")
                .doesNotContain(token);
    }

    // --- acceptance test 9: the first administrator -----------------------------------------------------

    @Test
    void bootstrapCreatesExactlyOneAdministratorAndIsIdempotent() throws Exception {
        bootstrap.run(null);
        bootstrap.run(null);

        Integer admins = jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMINISTRATOR'", Integer.class);
        assertThat(admins).isEqualTo(1);
    }

    @Test
    void healthEndpointStaysPublicForTheComposeHealthCheck() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    // --- helpers ---------------------------------------------------------------------------------------

    private org.springframework.test.web.servlet.RequestBuilder login(String email, String password, Boolean keep) {
        String keepJson = keep == null ? "" : ",\"keepSignedIn\":" + keep;
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"" + keepJson + "}");
    }

    private String signInBody(String email, String password, boolean keep) throws Exception {
        MvcResult result = mvc.perform(login(email, password, keep)).andExpect(status().isOk()).andReturn();
        return result.getResponse().getContentAsString();
    }

    private String signIn(String email, String password, boolean keep) throws Exception {
        return JsonPath.read(signInBody(email, password, keep), "$.accessToken");
    }

    private String failedSignInBody(String email, String password) throws Exception {
        return mvc.perform(login(email, password, false))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
    }

    private String mint(Long userId, Role role, int version, Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(userId))
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim(TokenService.ROLE_CLAIM, role.name())
                .claim(TokenService.VERSION_CLAIM, version)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
