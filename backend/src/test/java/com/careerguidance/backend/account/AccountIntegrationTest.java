package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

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
import com.careerguidance.backend.password.SetPasswordTokens;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The acceptance tests of FR-12 (registration) and FR-11 (recovery), end to end: real HTTP through the
 * security chain, real PostgreSQL, and real SMTP into Mailpit. Every link followed here is the one the
 * message actually carried.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ PostgresTestcontainersConfiguration.class, MailpitTestcontainersConfiguration.class })
class AccountIntegrationTest {

    private static final String NEW_ADDRESS = "wanjiru.kamau@strathmore.edu";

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

    // ===== FR-12: registration ================================================================================

    /** FR-12 acceptance 1. */
    @Test
    void newAddressRegistersSetsAPasswordThroughTheLinkAndSignsIn() throws Exception {
        String registrationBody = register(" Wanjiru.Kamau@Strathmore.edu ", true)
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        assertThat(registrationBody).isEmpty();

        Mailpit.Message message = mailpit.awaitMessages(1).getFirst();
        assertThat(message.to()).isEqualTo(NEW_ADDRESS);
        assertThat(message.subject()).isEqualTo("Finish creating your account — Career Guidance Platform");
        assertThat(message.text()).contains("http://localhost:8081/set-password#token=")
                .contains("This link works once and expires in 30 minutes.");

        User created = users.findByEmail(NEW_ADDRESS).orElseThrow();
        assertThat(created.hasPassword()).isFalse();
        assertThat(created.getConsentedAt()).isNotNull();

        setPassword(Mailpit.tokenIn(message), "My first passw0rd!").andExpect(status().isNoContent());
        signIn(NEW_ADDRESS, "My first passw0rd!").andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STUDENT"));
    }

    /** FR-12 acceptance 2: identical response, the other message, and no second account. */
    @Test
    void existingAddressGetsTheSameResponseAndTheAlreadyRegisteredMessage() throws Exception {
        MvcResult first = register(NEW_ADDRESS, true).andExpect(status().isAccepted()).andReturn();
        mailpit.awaitMessages(1);
        MvcResult second = register(NEW_ADDRESS, true).andExpect(status().isAccepted()).andReturn();

        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(second.getResponse().getHeaderNames()).isEqualTo(first.getResponse().getHeaderNames());
        List<Mailpit.Message> messages = mailpit.awaitMessages(2);
        assertThat(messages.getFirst().subject()).isEqualTo("You already have an account — Career Guidance Platform");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, NEW_ADDRESS))
                .isEqualTo(1);
    }

    /** FR-12 acceptance 3. */
    @Test
    void addressOutsideTheAllowlistIsRefusedAndNothingHappens() throws Exception {
        register("someone@gmail.com", true)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[0].message").value("Registration is open to addresses at: strathmore.edu"));
        register("someone@students.strathmore.edu", true).andExpect(status().isBadRequest());
        assertNothingStoredOrSent();
    }

    /** FR-12 acceptance 4. */
    @Test
    void missingOrRefusedConsentIsRejectedAndNothingHappens() throws Exception {
        register(NEW_ADDRESS, false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("consentAccepted"))
                .andExpect(jsonPath("$.errors[0].message").value("must be accepted"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + NEW_ADDRESS + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("consentAccepted"));
        assertNothingStoredOrSent();
    }

    /** FR-12 acceptance 5. */
    @Test
    void anUnfinishedRegistrationCannotSignIn() throws Exception {
        register(NEW_ADDRESS, true).andExpect(status().isAccepted());
        mailpit.awaitMessages(1);
        signIn(NEW_ADDRESS, "any password at all").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Email or password is incorrect."));
    }

    /** FR-12 rule 3: re-registering a deactivated account's address sends nothing and creates nothing. */
    @Test
    void registeringADeactivatedAccountsAddressSendsNothing() throws Exception {
        User student = users.save(User.newStudent("inactive@strathmore.edu", Instant.now()));
        jdbc.update("UPDATE users SET active = false WHERE user_id = ?", student.getId());

        register("inactive@strathmore.edu", true).andExpect(status().isAccepted());
        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(tokenRows()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = 'inactive@strathmore.edu'",
                Integer.class)).isEqualTo(1);
    }

    // ===== FR-11: recovery ====================================================================================

    /** FR-11 acceptance 1, including revocation of a token issued before the reset. */
    @Test
    void knownAddressGetsOneMessageWhoseLinkResetsThePassword() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        String oldToken = JsonPath.read(signIn(NEW_ADDRESS, "old password here").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        Mailpit.Message message = mailpit.awaitMessages(1).getFirst();
        assertThat(message.subject()).isEqualTo("Reset your password — Career Guidance Platform");

        setPassword(Mailpit.tokenIn(message), "New passw0rd here!").andExpect(status().isNoContent());
        signIn(NEW_ADDRESS, "old password here").andExpect(status().isUnauthorized());
        signIn(NEW_ADDRESS, "New passw0rd here!").andExpect(status().isOk());
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken))
                .andExpect(status().isUnauthorized());
    }

    /** FR-11 acceptance 2: unknown, administrator and deactivated addresses all look the same. */
    @Test
    void ineligibleAddressesGetTheIdenticalResponseAndNothingIsSentOrStored() throws Exception {
        User inactive = existingStudent("inactive@strathmore.edu", "a password here");
        jdbc.update("UPDATE users SET active = false WHERE user_id = ?", inactive.getId());
        existingStudent(NEW_ADDRESS, "a password here");

        MvcResult known = requestReset(NEW_ADDRESS).andExpect(status().isAccepted()).andReturn();
        mailpit.awaitMessages(1);
        mailpit.deleteAll();
        jdbc.execute("DELETE FROM password_tokens");

        for (String address : List.of("nobody@strathmore.edu", "admin@test.local", "inactive@strathmore.edu")) {
            MvcResult result = requestReset(address).andExpect(status().isAccepted()).andReturn();
            assertThat(result.getResponse().getContentAsString())
                    .isEqualTo(known.getResponse().getContentAsString());
            assertThat(result.getResponse().getHeaderNames()).isEqualTo(known.getResponse().getHeaderNames());
        }
        assertNothingStoredOrSent();
    }

    /** FR-11 acceptance 3. */
    @Test
    void aReusedLinkIsRejectedAndThePasswordStaysAsFirstSet() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String token = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());

        setPassword(token, "First new passw0rd!").andExpect(status().isNoContent());
        setPassword(token, "Second new passw0rd!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(InvalidLinkException.MESSAGE));
        signIn(NEW_ADDRESS, "First new passw0rd!").andExpect(status().isOk());
        signIn(NEW_ADDRESS, "Second new passw0rd!").andExpect(status().isUnauthorized());
    }

    /** FR-11 acceptance 4. */
    @Test
    void anExpiredLinkIsRejected() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String token = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());
        jdbc.update("UPDATE password_tokens SET expires_at = now() - interval '1 minute'");

        setPassword(token, "New passw0rd here!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(InvalidLinkException.MESSAGE));
        signIn(NEW_ADDRESS, "old password here").andExpect(status().isOk());
    }

    /** FR-11 acceptance 5. */
    @Test
    void aTamperedLinkIsRejected() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String token = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());
        char last = token.charAt(token.length() - 1);
        String tampered = token.substring(0, token.length() - 1) + (last == 'A' ? 'B' : 'A');

        setPassword(tampered, "New passw0rd here!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(InvalidLinkException.MESSAGE));
        setPassword(token, "New passw0rd here!").andExpect(status().isNoContent());
    }

    /** FR-11 acceptance 6. */
    @Test
    void aSupersededLinkIsRejectedAndOnlyTheLatestWorks() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String first = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());
        requestReset(NEW_ADDRESS);
        String second = Mailpit.tokenIn(mailpit.awaitMessages(2).getFirst());
        assertThat(second).isNotEqualTo(first);

        setPassword(first, "New passw0rd here!").andExpect(status().isBadRequest());
        setPassword(second, "New passw0rd here!").andExpect(status().isNoContent());
    }

    /**
     * FR-11 acceptance 7 with Decision 100(a)'s rule: a refused password names everything it still needs, or why it was
     * refused, and does not use the link up.
     */
    @Test
    void aWeakPasswordIsRejectedByFieldAndTheSameLinkThenWorks() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String token = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());

        setPassword(token, "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("newPassword"))
                .andExpect(jsonPath("$.errors[0].message").value("Needs 12 to 64 characters, an upper-case letter, a number"
                        + " and a special character, such as ! or #."));
        setPassword(token, "Aé1!" + "é".repeat(35))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(com.careerguidance.backend.auth.PasswordRules.BYTES_MESSAGE));
        setPassword(token, "A good passw0rd!!").andExpect(status().isNoContent());
    }

    /** Decision 100(a): a common password, however it is dressed up, is refused, and the link still works. */
    @Test
    void aCommonPasswordIsRefusedAndTheLinkStillWorks() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String token = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());

        // The done-when case: Password1! is ten characters, so the length is what it is told first.
        setPassword(token, "Password1!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Needs 12 to 64 characters."));
        for (String common : List.of("Password123!", "P@ssw0rd2026!", "Strathmore2026!", "Qwerty123456!")) {
            setPassword(token, common)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].message").value(com.careerguidance.backend.auth.PasswordRules.COMMON_MESSAGE));
        }
        setPassword(token, "Tea at Kilimani 4pm!").andExpect(status().isNoContent());
        signIn(NEW_ADDRESS, "Tea at Kilimani 4pm!").andExpect(status().isOk());
    }

    /** Decision 100(a): a password containing the address's local part, or a piece of it, is refused; the link still works. */
    @Test
    void aPasswordContainingTheEmailAddressIsRefused() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        requestReset(NEW_ADDRESS);
        String token = Mailpit.tokenIn(mailpit.awaitMessages(1).getFirst());

        for (String withEmail : List.of("Wanjiru.Kamau#2026", "MyNameIsWanjiru#9", "Kam@u and 7 others")) {
            setPassword(token, withEmail)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].message").value(com.careerguidance.backend.auth.PasswordRules.EMAIL_MESSAGE));
        }
        setPassword(token, "A good passw0rd!!").andExpect(status().isNoContent());
    }

    /** Decision 100(a): an account whose password was set under the old rule of 8 characters still signs in. */
    @Test
    void anOldShortPasswordStillSignsIn() throws Exception {
        existingStudent(NEW_ADDRESS, "eight ch");
        signIn(NEW_ADDRESS, "eight ch").andExpect(status().isOk());
    }

    /** FR-11 acceptance 8(a), with the limit Decision 90 raised from 3 to 5 (v2 plan 6.4): the sixth message within an hour is not sent. */
    @Test
    void theSixthMessageForAnAccountWithinAnHourIsSilentlyNotSent() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        for (int i = 0; i < 5; i++) {
            requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        }
        mailpit.awaitMessages(5);

        MvcResult sixth = requestReset(NEW_ADDRESS).andExpect(status().isAccepted()).andReturn();
        assertThat(sixth.getResponse().getContentAsString()).isEmpty();
        assertThat(mailpit.countAfterSettling()).isEqualTo(5);
        assertThat(tokenRows()).isEqualTo(5);
    }

    /** FR-11 acceptance 8(b): past the platform-wide daily limit, nothing is stored or sent. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void pastTheDailyLimitNothingIsSentAndNoAccountIsCreated(CapturedOutput output) throws Exception {
        User other = existingStudent("other@strathmore.edu", "a password here");
        jdbc.update("INSERT INTO password_tokens (user_id, token_hash, created_at, expires_at, used_at) "
                + "SELECT ?, md5(g::text) || md5((g + 1000)::text), now() - interval '1 hour', now(), now() "
                + "FROM generate_series(1, 80) g", other.getId());
        existingStudent(NEW_ADDRESS, "old password here");

        requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        register("brand.new@strathmore.edu", true).andExpect(status().isAccepted());

        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(tokenRows()).isEqualTo(80);
        assertThat(users.findByEmail("brand.new@strathmore.edu")).isEmpty();
        assertThat(output.getAll()).contains("The daily limit on account messages has been reached")
                .doesNotContain(NEW_ADDRESS).doesNotContain("brand.new@strathmore.edu");
    }

    /** FR-11 acceptance 9: only hashes are stored; no token, link or address reaches the log. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void onlyTheHashIsStoredAndNothingSecretIsLogged(CapturedOutput output) throws Exception {
        register(NEW_ADDRESS, true).andExpect(status().isAccepted());
        Mailpit.Message message = mailpit.awaitMessages(1).getFirst();
        String token = Mailpit.tokenIn(message);
        setPassword(token, "My first passw0rd!").andExpect(status().isNoContent());
        setPassword(token, "My second passw0rd!").andExpect(status().isBadRequest());

        String stored = jdbc.queryForObject("SELECT token_hash FROM password_tokens", String.class);
        assertThat(stored).isEqualTo(SetPasswordTokens.hash(token)).isNotEqualTo(token).hasSize(64);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_tokens WHERE token_hash = ?",
                Integer.class, token)).isZero();
        assertThat(output.getAll())
                .doesNotContain(token)
                .doesNotContain(stored)
                .doesNotContain("set-password#token")
                .doesNotContain(NEW_ADDRESS)
                .doesNotContain("My first passw0rd!");
    }

    @Test
    void settingAPasswordNeedsNoTokenButARealLink() throws Exception {
        setPassword("not-a-real-token", "A good passw0rd!!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(InvalidLinkException.MESSAGE));
    }

    @Test
    void aMalformedResetRequestNamesTheField() throws Exception {
        requestReset("not-an-email")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    // ===== helpers ============================================================================================

    private void assertNothingStoredOrSent() {
        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(tokenRows()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT' AND active", Integer.class))
                .isLessThanOrEqualTo(1);
        assertThat(users.findByEmail("someone@gmail.com")).isEmpty();
    }

    private int tokenRows() {
        return jdbc.queryForObject("SELECT count(*) FROM password_tokens", Integer.class);
    }

    private User existingStudent(String email, String password) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(password));
        return users.save(student);
    }

    private ResultActions register(String email, boolean consent) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"consentAccepted\":" + consent + "}"));
    }

    private ResultActions requestReset(String email) throws Exception {
        return mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"));
    }

    private ResultActions setPassword(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"newPassword\":\"" + password + "\"}"));
    }

    private ResultActions signIn(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }
}
