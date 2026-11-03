package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * Decision 100(b)'s limit on failed sign-ins through real HTTP: repeated wrong passwords meet it, the refusal is the same
 * for an address with an account and one without, a right password during the wait is refused too, and an origin trying
 * many addresses meets its own limit. Its own small limits, so its own context.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
@TestPropertySource(properties = { "app.auth.sign-in-limit.per-address=3", "app.auth.sign-in-limit.per-origin=6" })
class SignInLimitIntegrationTest {

    private static final String STUDENT = "akinyi.otieno@strathmore.edu";
    private static final String PASSWORD = "Mango-Lorry-Sunrise-42";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SignInLimit limit;

    @BeforeEach
    void freshAccount() {
        limit.clear();
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        User student = User.newStudent(STUDENT, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        users.save(student);
    }

    @Test
    void repeatedWrongPasswordsMeetTheLimitAndEvenTheRightOneWaits() throws Exception {
        for (int i = 0; i < 3; i++) {
            signIn(STUDENT, "Wrong-guess-" + i, "198.51.100.10").andExpect(status().isUnauthorized());
        }
        MvcResult limited = signIn(STUDENT, PASSWORD, "198.51.100.10")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andReturn();
        assertThat(limited.getResponse().getContentAsString())
                .contains("Too many sign-in attempts. Wait 60 seconds and try again.")
                .doesNotContain("token");
    }

    @Test
    void theRefusalIsTheSameWhetherOrNotAnAccountExists() throws Exception {
        for (int i = 0; i < 3; i++) {
            signIn(STUDENT, "Wrong-guess-" + i, "198.51.100.11");
            signIn("nobody.here@strathmore.edu", "Wrong-guess-" + i, "198.51.100.12");
        }
        String known = signIn(STUDENT, "Another-guess-1", "198.51.100.11").andExpect(status().isTooManyRequests())
                .andReturn().getResponse().getContentAsString();
        String unknown = signIn("nobody.here@strathmore.edu", "Another-guess-1", "198.51.100.12")
                .andExpect(status().isTooManyRequests()).andReturn().getResponse().getContentAsString();
        assertThat(unknown).isEqualTo(known);
    }

    @Test
    void anOriginTryingManyAddressesMeetsItsOwnLimitWhileOthersSignIn() throws Exception {
        for (int i = 0; i < 6; i++) {
            signIn("student" + i + "@strathmore.edu", "Wrong-guess-1", "203.0.113.50").andExpect(status().isUnauthorized());
        }
        signIn(STUDENT, PASSWORD, "203.0.113.50").andExpect(status().isTooManyRequests());
        signIn(STUDENT, PASSWORD, "203.0.113.51").andExpect(status().isOk());
    }

    @Test
    void studentsMistypingOnOneCampusNetworkDoNotHoldUpAnotherStudent() throws Exception {
        // Decision 102(k): six failures from one origin, but only two addresses, so the origin's limit of six is not met
        for (int i = 0; i < 3; i++) {
            signIn("wanjiru@strathmore.edu", "Wrong-guess-" + i, "203.0.113.60").andExpect(status().isUnauthorized());
            signIn("otieno@strathmore.edu", "Wrong-guess-" + i, "203.0.113.60").andExpect(status().isUnauthorized());
        }
        signIn(STUDENT, PASSWORD, "203.0.113.60").andExpect(status().isOk());
    }

    private ResultActions signIn(String email, String password, String origin) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header(ClientOrigin.HEADER, origin)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }
}
