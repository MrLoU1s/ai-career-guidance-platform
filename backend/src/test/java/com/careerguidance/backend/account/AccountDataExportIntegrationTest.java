package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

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
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Decision 154: "Download my data". A student gets their own copy and nobody else's, with no password or hash in it; it needs a recent
 * sign-in and is limited to one an hour; an administrator or an anonymous caller is refused.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class AccountDataExportIntegrationTest {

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

    @Autowired
    private JwtEncoder encoder;

    @Autowired
    private AccountDataExportController controller;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        ((java.util.concurrent.ConcurrentHashMap<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(controller, "lastCopy")).clear();
    }

    @Test
    void aStudentGetsTheirOwnCopyAndNobodyElses() throws Exception {
        User mine = student("mine@strathmore.edu");
        User theirs = student("theirs@strathmore.edu");
        jdbc.update("INSERT INTO student_profiles (user_id, aspiration) VALUES (?, 'my-own-marker-skill')", mine.getId());
        jdbc.update("INSERT INTO student_profiles (user_id, aspiration) VALUES (?, 'someone-elses-marker-skill')", theirs.getId());
        long conversation = jdbc.queryForObject("INSERT INTO conversations (user_id, started_at) VALUES (?, now()) RETURNING conversation_id",
                Long.class, mine.getId());
        jdbc.update("INSERT INTO messages (conversation_id, sender, content, created_at) VALUES (?, 'STUDENT', 'my own question marker', now())",
                conversation);
        long otherConversation = jdbc.queryForObject(
                "INSERT INTO conversations (user_id, started_at) VALUES (?, now()) RETURNING conversation_id", Long.class, theirs.getId());
        jdbc.update("INSERT INTO messages (conversation_id, sender, content, created_at) VALUES (?, 'STUDENT', 'their private question marker', now())",
                otherConversation);
        jdbc.update("INSERT INTO llm_usage (day, user_id, use, model, tokens_in, tokens_cached, tokens_out) VALUES (current_date, ?, 'chat', 'm', 10, 0, 5)",
                mine.getId());
        // a one-time token: only its hash is stored, and it is never part of a copy
        jdbc.update("INSERT INTO password_tokens (user_id, token_hash, created_at, expires_at) VALUES (?, 'hash-that-must-not-leave', now(), now() + interval '1 hour')",
                mine.getId());

        MvcResult result = mvc.perform(get("/api/account/data-export").header(HttpHeaders.AUTHORIZATION, "Bearer " + signIn("mine@strathmore.edu")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        String body = result.getResponse().getContentAsString();

        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION)).startsWith("attachment").contains("tunzacv-my-data-");
        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
        assertThat(body).contains("mine@strathmore.edu").contains("my-own-marker-skill").contains("my own question marker");
        assertThat(body).doesNotContain("theirs@strathmore.edu").doesNotContain("someone-elses-marker-skill")
                .doesNotContain("their private question marker");
        assertThat(body).doesNotContain("password_hash").doesNotContain("$2a$").doesNotContain("hash-that-must-not-leave")
                .doesNotContain("token_hash").doesNotContain("token_version").doesNotContain("password_tokens");
        java.util.List<String> tables = JsonPath.read(body, "$.parts[*].table");
        assertThat(tables).contains("users", "student_profiles", "conversations", "messages", "llm_usage")
                .doesNotContain("password_tokens", "gap_log", "admin_actions", "kb_passages");
        java.util.List<java.util.List<Object>> usageRows = JsonPath.read(body, "$.parts[?(@.table=='llm_usage')].rows");
        assertThat(usageRows).hasSize(1);
        assertThat(usageRows.getFirst()).hasSize(1);
    }

    @Test
    void aCopyNeedsARecentSignInAndIsLimitedToOneAnHour() throws Exception {
        User student = student("recent@strathmore.edu");

        // a session that is an hour old: refused, and nothing is built
        mvc.perform(get("/api/account/data-export").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenIssuedAt(student, Instant.now().minus(1, ChronoUnit.HOURS))))
                .andExpect(status().isForbidden());

        String fresh = signIn("recent@strathmore.edu");
        mvc.perform(get("/api/account/data-export").header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh)).andExpect(status().isOk());
        mvc.perform(get("/api/account/data-export").header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh)).andExpect(status().isTooManyRequests());
    }

    @Test
    void anAdministratorAndAnAnonymousCallerAreRefused() throws Exception {
        mvc.perform(get("/api/account/data-export")).andExpect(status().isUnauthorized());
        MvcResult admin = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"admin@test.local\",\"password\":\"Test-Fixture-Value-7!\"}")).andExpect(status().isOk()).andReturn();
        String token = JsonPath.read(admin.getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get("/api/account/data-export").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isForbidden());
    }

    private User student(String email) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        return users.save(student);
    }

    private String signIn(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    /** A token as the server would have issued it at {@code issuedAt}. */
    private String tokenIssuedAt(User user, Instant issuedAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(String.valueOf(user.getId())).issuedAt(issuedAt)
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS)).claim("role", user.getRole().name())
                .claim("ver", user.getTokenVersion()).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
