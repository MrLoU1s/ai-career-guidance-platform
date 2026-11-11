package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

/**
 * Sign in with Google (Decision 134; sprint-8e-specification.md, FR-01 rules G1 to G10) on a real PostgreSQL, with Google itself
 * replaced by a stub: no test calls Google. The stub stands where Google stands, so it holds what Google would be sent (the return
 * address, the state, the nonce) and answers a code only when the nonce it is asked about is the one that sign-in was started with.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ PostgresTestcontainersConfiguration.class, GoogleSignInIntegrationTest.Stubs.class })
class GoogleSignInIntegrationTest {

    static class StubGoogle implements GoogleIdentity {
        volatile boolean offered = true;
        volatile Person person = new Person("Wanjiru.Kamau@Gmail.com", "Wanjiru Kamau");
        volatile String redirectUri;
        volatile String nonce;

        @Override
        public boolean offered() {
            return offered;
        }

        @Override
        public String authorisationAddress(String redirect, String state, String sentNonce) {
            redirectUri = redirect;
            nonce = sentNonce;
            return "https://google.test/auth?state=" + state;
        }

        /** As Google would: the person, only for the code it issued, the return address it was given and that sign-in's nonce. */
        @Override
        public Optional<Person> exchange(String code, String redirect, String askedNonce) {
            boolean right = "the-code-google-issued".equals(code) && redirect.equals(redirectUri) && askedNonce.equals(nonce);
            return right ? Optional.ofNullable(person) : Optional.empty();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        @Bean
        @Primary
        StubGoogle stubGoogle() {
            return new StubGoogle();
        }
    }

    private static final String ADDRESS = "wanjiru.kamau@gmail.com";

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
    private StubGoogle google;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        google.offered = true;
        google.person = new GoogleIdentity.Person("Wanjiru.Kamau@Gmail.com", "Wanjiru Kamau");
    }

    @Test
    void startSendsTheBrowserToGoogleWithTheReturnAddressBuiltFromTheBaseAddressAndACookieOnlyThisPathReads() throws Exception {
        mvc.perform(get("/api/auth/providers")).andExpect(status().isOk()).andExpect(jsonPath("$.google").value(true));
        MvcResult started = mvc.perform(get("/api/auth/google/start").header(HttpHeaders.HOST, "evil.example")).andExpect(status().isFound())
                .andReturn();
        // from APP_BASE_URL (the test's http://localhost:8081), character for character, whatever Host the request claimed
        assertThat(google.redirectUri).isEqualTo("http://localhost:8081/api/auth/google/callback");
        assertThat(started.getResponse().getHeader(HttpHeaders.LOCATION)).startsWith("https://google.test/auth?state=");
        String cookie = started.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/api/auth/google").contains("Max-Age=600");
        assertThat(google.nonce).isNotBlank().isNotEqualTo(stateOf(started));
    }

    @Test
    void aReturnThisBrowserDidNotStartOrWithAWrongStateOrNonceSignsNobodyInAndCreatesNothing() throws Exception {
        MvcResult started = mvc.perform(get("/api/auth/google/start")).andReturn();
        Cookie cookie = started.getResponse().getCookie(GoogleSignInController.COOKIE);
        String state = stateOf(started);

        // no cookie: someone else's browser
        assertFailed(mvc.perform(get("/api/auth/google/callback").param("code", "the-code-google-issued").param("state", state)).andReturn());
        // a wrong state
        assertFailed(mvc.perform(get("/api/auth/google/callback").cookie(cookie).param("code", "the-code-google-issued")
                .param("state", state + "x")).andReturn());
        // a state from another sign-in: its cookie does not match
        MvcResult other = mvc.perform(get("/api/auth/google/start")).andReturn();
        assertFailed(mvc.perform(get("/api/auth/google/callback").cookie(cookie).param("code", "the-code-google-issued")
                .param("state", stateOf(other))).andReturn());
        // the first sign-in's own state and cookie, but Google's token was made for the later sign-in's nonce
        assertFailed(mvc.perform(get("/api/auth/google/callback").cookie(cookie).param("code", "the-code-google-issued")
                .param("state", state)).andReturn());
        // Google refusing the code, or saying the address is not verified, is the same answer
        MvcResult fresh = mvc.perform(get("/api/auth/google/start")).andReturn();
        google.person = null;
        assertFailed(mvc.perform(get("/api/auth/google/callback").cookie(fresh.getResponse().getCookie(GoogleSignInController.COOKIE))
                .param("code", "the-code-google-issued").param("state", stateOf(fresh))).andReturn());
        assertThat(users.findByEmail(ADDRESS)).isEmpty();
    }

    @Test
    void aNewAddressHasNoAccountUntilTheConsentIsAgreedAndThenOneWithTheNameAndTheCurrentConsent() throws Exception {
        Map<String, String> returned = signInWithGoogle();
        assertThat(returned.get("page")).isEqualTo("http://localhost:8081/create-account");
        assertThat(returned).containsEntry("google", "new").containsEntry("email", ADDRESS).containsEntry("name", "Wanjiru Kamau");
        assertThat(returned).doesNotContainKey("token");
        assertThat(users.findByEmail(ADDRESS)).as("nothing is stored before the student agrees").isEmpty();

        String body = "{\"pending\":\"" + returned.get("pending") + "\",\"consentAccepted\":%s}";
        mvc.perform(post("/api/auth/google/complete").contentType(MediaType.APPLICATION_JSON).content(body.formatted("false")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("consentAccepted"));
        mvc.perform(post("/api/auth/google/complete").contentType(MediaType.APPLICATION_JSON)
                .content("{\"pending\":\"" + returned.get("pending") + "x\",\"consentAccepted\":true}")).andExpect(status().isUnauthorized());
        assertThat(users.findByEmail(ADDRESS)).isEmpty();

        String session = mvc.perform(post("/api/auth/google/complete").contentType(MediaType.APPLICATION_JSON).content(body.formatted("true")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STUDENT")).andReturn().getResponse().getContentAsString();
        User made = users.findByEmail(ADDRESS).orElseThrow();
        assertThat(made.getDisplayName()).isEqualTo("Wanjiru Kamau");
        assertThat(made.getConsentVersion()).isEqualTo(User.CONSENT_VERSION);
        assertThat(made.hasPassword()).isFalse();
        // only the address and the name were kept: the users row has no column for anything else of Google's
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'users'", String.class))
                .noneMatch(column -> column.contains("google") || column.contains("picture") || column.contains("subject"));
        mvc.perform(get("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + JsonPath.read(session, "$.accessToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Wanjiru Kamau"));
        // pressed twice, it is still one account
        mvc.perform(post("/api/auth/google/complete").contentType(MediaType.APPLICATION_JSON).content(body.formatted("true")))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, ADDRESS)).isEqualTo(1);
    }

    @Test
    void anAddressWithAnAccountIsSignedInAsThatAccountAndNotDuplicated() throws Exception {
        User student = User.newStudent(ADDRESS, Instant.now());
        student.changePassword(passwordEncoder.encode("a password here"));
        users.save(student);

        Map<String, String> returned = signInWithGoogle();
        assertThat(returned.get("page")).isEqualTo("http://localhost:8081/sign-in");
        assertThat(returned).containsEntry("google", "ok").containsEntry("role", "STUDENT");
        mvc.perform(get("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + returned.get("token")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(ADDRESS));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT'", Integer.class)).isEqualTo(1);
        assertThat(users.findByEmail(ADDRESS).orElseThrow().getDisplayName()).as("Google's name does not overwrite the account's").isNull();
    }

    @Test
    void theAdministratorAndADeactivatedAccountAreRefusedAndALockedOneIsToldItsDeletionIsWaiting() throws Exception {
        google.person = new GoogleIdentity.Person(jdbc.queryForObject("SELECT email FROM users WHERE role = 'ADMINISTRATOR'", String.class),
                "Administrator");
        assertThat(signInWithGoogle()).containsEntry("google", "failed").doesNotContainKey("token");

        google.person = new GoogleIdentity.Person(ADDRESS, "Wanjiru Kamau");
        User student = users.save(User.newStudent(ADDRESS, Instant.now()));
        student.deactivate();
        users.save(student);
        assertThat(signInWithGoogle()).containsEntry("google", "failed").doesNotContainKey("token");

        jdbc.update("UPDATE users SET active = true, deletion_due_at = now() + interval '14 days' WHERE email = ?", ADDRESS);
        assertThat(signInWithGoogle()).containsEntry("google", "scheduled").doesNotContainKey("token");
    }

    @Test
    void withoutTheClientsIdOrSecretGoogleIsNotOffered() throws Exception {
        google.offered = false;
        mvc.perform(get("/api/auth/providers")).andExpect(jsonPath("$.google").value(false));
        mvc.perform(get("/api/auth/google/start")).andExpect(status().isNotFound());
        assertFailed(mvc.perform(get("/api/auth/google/callback").param("code", "x").param("state", "y")).andReturn());
        assertThat(new HttpGoogleIdentity(new HttpGoogleIdentity.Properties("an-id", "")).offered()).isFalse();
        assertThat(new HttpGoogleIdentity(new HttpGoogleIdentity.Properties(" ", "a-secret")).offered()).isFalse();
        assertThat(new HttpGoogleIdentity(new HttpGoogleIdentity.Properties("an-id", "a-secret")).offered()).isTrue();
    }

    @Test
    void anIdentityTokenIsReadOnlyWithItsNonceAVerifiedAddressItsIssuerAndThisClientAsAudience() {
        Jwt.Builder token = Jwt.withTokenValue("t").header("alg", "RS256").issuer("https://accounts.google.com")
                .audience(java.util.List.of("this-client")).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
                .claim("nonce", "n-1").claim("email", "wanjiru.kamau@gmail.com").claim("email_verified", true).claim("name", "Wanjiru Kamau")
                .claim("sub", "1234567890").claim("picture", "https://example.org/p.png");

        assertThat(HttpGoogleIdentity.personOf(token.build(), "n-1")).contains(new GoogleIdentity.Person("wanjiru.kamau@gmail.com",
                "Wanjiru Kamau"));
        assertThat(HttpGoogleIdentity.personOf(token.build(), "n-2")).as("another sign-in's nonce").isEmpty();
        assertThat(HttpGoogleIdentity.personOf(token.claim("email_verified", false).build(), "n-1")).as("an unverified address").isEmpty();
        token.claim("email_verified", true);

        var validator = HttpGoogleIdentity.validator("this-client");
        assertThat(validator.validate(token.build()).hasErrors()).isFalse();
        assertThat(validator.validate(token.audience(java.util.List.of("another-client")).build()).hasErrors()).isTrue();
        token.audience(java.util.List.of("this-client"));
        assertThat(validator.validate(token.claim("iss", "https://accounts.example.org").build()).hasErrors()).isTrue();
        token.claim("iss", "accounts.google.com");
        assertThat(validator.validate(token.build()).hasErrors()).isFalse();
        assertThat(validator.validate(token.expiresAt(Instant.now().minusSeconds(600)).issuedAt(Instant.now().minusSeconds(900)).build())
                .hasErrors()).isTrue();
        assertThat(HttpGoogleIdentity.SCOPES).isEqualTo("openid email profile");
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------------------

    /** A whole sign-in as the browser makes it: start, then Google's return; the page it lands on and what its fragment holds. */
    private Map<String, String> signInWithGoogle() throws Exception {
        MvcResult started = mvc.perform(get("/api/auth/google/start")).andExpect(status().isFound()).andReturn();
        MvcResult returned = mvc.perform(get("/api/auth/google/callback").cookie(started.getResponse().getCookie(GoogleSignInController.COOKIE))
                .param("code", "the-code-google-issued").param("state", stateOf(started))).andExpect(status().isFound()).andReturn();
        // the cookie has done its work
        assertThat(returned.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        return fragmentOf(returned);
    }

    private static String stateOf(MvcResult started) {
        String location = started.getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring(location.indexOf("state=") + "state=".length());
    }

    private static Map<String, String> fragmentOf(MvcResult result) {
        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("page", location.substring(0, location.indexOf('#')));
        for (String pair : location.substring(location.indexOf('#') + 1).split("&")) {
            int eq = pair.indexOf('=');
            parts.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return parts;
    }

    private static void assertFailed(MvcResult result) {
        assertThat(result.getResponse().getStatus()).isEqualTo(302);
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo("http://localhost:8081/sign-in#google=failed");
    }
}
