package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.Mailpit;
import com.careerguidance.backend.MailpitTestcontainersConfiguration;
import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.auth.ClientOrigin;
import com.careerguidance.backend.password.SetPasswordTokens;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The acceptance tests of FR-12 (creating an account) and FR-11 (recovery) as Decision 134 changed them
 * (sprint-8e-specification.md): a six-digit code by email in place of every link, sign-up open to any address, and the account
 * made only when its code is proved. End to end: real HTTP through the security chain, real PostgreSQL, and real SMTP into
 * Mailpit. Every code typed here is the one the message actually carried.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ PostgresTestcontainersConfiguration.class, MailpitTestcontainersConfiguration.class })
class AccountIntegrationTest {

    /** Any domain: sign-up is open (the test configuration still names the old allowlist, which nothing reads). */
    private static final String NEW_ADDRESS = "wanjiru.kamau@gmail.com";
    private static final String NAME = "Wanjiru Kamau";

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
    @Autowired
    private AccountCodes codes;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        codes.forgetAll();
        bootstrap.run(null);
        mailpit.deleteAll();
    }

    // ===== FR-12: creating an account =========================================================================

    @Test
    void aNewAddressAtAnyDomainProvesItsCodeChoosesAPasswordAndSignsIn() throws Exception {
        String body = register(NAME, " Wanjiru.Kamau@Gmail.com ", true).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).isEmpty();
        assertThat(users.findByEmail(NEW_ADDRESS)).as("no account exists for an address nobody has proved").isEmpty();

        Mailpit.Message message = mailpit.awaitMessages(1).getFirst();
        assertThat(message.to()).isEqualTo(NEW_ADDRESS);
        assertThat(message.subject()).isEqualTo("Your code to finish creating your account");
        assertThat(message.text()).contains("The code works once and for 10 minutes.").doesNotContain("http").doesNotContain("#token");
        String code = Mailpit.codeIn(message);

        String token = verify(NEW_ADDRESS, "register", code, NAME, true).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        User made = users.findByEmail(NEW_ADDRESS).orElseThrow();
        assertThat(made.getDisplayName()).isEqualTo(NAME);
        assertThat(made.getConsentVersion()).isEqualTo(User.CONSENT_VERSION).isEqualTo(12);
        assertThat(made.getConsentedAt()).isNotNull();
        assertThat(made.hasPassword()).isFalse();
        // a code signs nobody in: there is no session in the answer, and no sign-in before the password is chosen
        assertThat(JsonPath.<java.util.Map<String, Object>>read(token, "$").keySet()).containsExactly("token");
        signIn(NEW_ADDRESS, "My first passw0rd!").andExpect(status().isUnauthorized());

        setPassword(JsonPath.read(token, "$.token"), "My first passw0rd!").andExpect(status().isNoContent());
        signIn(NEW_ADDRESS, "My first passw0rd!").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STUDENT"));
    }

    @Test
    void anExistingAddressGetsTheSameResponseAndACodeThatLeadsOnlyToAPassword() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        String forNew = register(NAME, "someone.else@yahoo.com", true).andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString();
        var existing = register("Mallory", NEW_ADDRESS, true).andExpect(status().isAccepted()).andReturn().getResponse();
        assertThat(existing.getContentAsString()).isEqualTo(forNew).isEmpty();

        List<Mailpit.Message> messages = mailpit.awaitMessages(2);
        Mailpit.Message already = messages.stream().filter(m -> m.to().equals(NEW_ADDRESS)).findFirst().orElseThrow();
        assertThat(already.subject()).isEqualTo("You already have an account");

        String token = JsonPath.read(verify(NEW_ADDRESS, "register", Mailpit.codeIn(already), "Mallory", true)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");
        assertThat(users.findByEmail(NEW_ADDRESS).orElseThrow().getDisplayName()).as("the name typed changes nothing on an account")
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, NEW_ADDRESS)).isEqualTo(1);
        setPassword(token, "New passw0rd here!").andExpect(status().isNoContent());
        signIn(NEW_ADDRESS, "New passw0rd here!").andExpect(status().isOk());
    }

    @Test
    void aMissingNameOrConsentIsRejectedAndNothingHappens() throws Exception {
        register(NAME, NEW_ADDRESS, false).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("consentAccepted"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + NAME + "\",\"email\":\"" + NEW_ADDRESS + "\"}")).andExpect(status().isBadRequest());
        register("   ", NEW_ADDRESS, true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name"));
        register("x".repeat(81), NEW_ADDRESS, true).andExpect(status().isBadRequest());
        assertNothingStoredOrSent();
    }

    @Test
    void aProvedCodeWithoutItsConsentOrNameCreatesNothing() throws Exception {
        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(1).getFirst());
        verify(NEW_ADDRESS, "register", code, NAME, false).andExpect(status().isBadRequest());
        assertThat(users.findByEmail(NEW_ADDRESS)).isEmpty();
    }

    @Test
    void aWrongAnExpiredAUsedAndANeverSentCodeAreOneAnswerAndTheFifthWrongTryCancelsTheCode() throws Exception {
        // never sent: an address with no code and no account
        String unknown = verify("nobody@example.org", "register", "123456", NAME, true).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(InvalidCodeException.MESSAGE)).andReturn().getResponse().getContentAsString();

        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(1).getFirst());
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 5; i++) {
            String answer = verify(NEW_ADDRESS, "register", wrong, NAME, true).andExpect(status().isBadRequest()).andReturn().getResponse()
                    .getContentAsString();
            assertThat(answer).isEqualTo(unknown);
        }
        // five wrong tries cancelled it: the right code no longer works, with the same answer
        assertThat(verify(NEW_ADDRESS, "register", code, NAME, true).andExpect(status().isBadRequest()).andReturn().getResponse()
                .getContentAsString()).isEqualTo(unknown);
        assertThat(users.findByEmail(NEW_ADDRESS)).isEmpty();

        // a new code works once; used again it is the same answer; and a code past its time is the same answer
        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        String second = Mailpit.codeIn(mailpit.awaitMessages(2).getFirst());
        // a registration code does not prove a reset
        verify(NEW_ADDRESS, "reset", second, null, false).andExpect(status().isBadRequest());
        verify(NEW_ADDRESS, "register", second, NAME, true).andExpect(status().isOk());
        assertThat(verify(NEW_ADDRESS, "register", second, NAME, true).andExpect(status().isBadRequest()).andReturn().getResponse()
                .getContentAsString()).isEqualTo(unknown);

        requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        String third = Mailpit.codeIn(mailpit.awaitMessages(3).getFirst());
        jdbc.update("UPDATE account_codes SET expires_at = now() - interval '1 second' WHERE used_at IS NULL");
        assertThat(verify(NEW_ADDRESS, "reset", third, null, false).andExpect(status().isBadRequest()).andReturn().getResponse()
                .getContentAsString()).isEqualTo(unknown);
    }

    @Test
    void aNewerCodeCancelsTheOneBeforeIt() throws Exception {
        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        String first = Mailpit.codeIn(mailpit.awaitMessages(1).getFirst());
        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        String second = Mailpit.codeIn(mailpit.awaitMessages(2).getFirst());
        if (!first.equals(second)) {
            verify(NEW_ADDRESS, "register", first, NAME, true).andExpect(status().isBadRequest());
        }
        verify(NEW_ADDRESS, "register", second, NAME, true).andExpect(status().isOk());
    }

    @Test
    void aDeactivatedAccountsAddressAndTheAdministratorsAreSentNothing() throws Exception {
        User student = existingStudent(NEW_ADDRESS, "old password here");
        student.deactivate();
        users.save(student);
        String admin = jdbc.queryForObject("SELECT email FROM users WHERE role = 'ADMINISTRATOR'", String.class);

        assertThat(register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString())
                .isEmpty();
        register(NAME, admin, true).andExpect(status().isAccepted());
        requestReset(admin).andExpect(status().isAccepted());
        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(codeRows()).isZero();
    }

    // ===== FR-11: recovery ====================================================================================

    @Test
    void aKnownAddressGetsOneCodeThatLeadsToANewPasswordAndTheOldOneStops() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        assertThat(requestReset(NEW_ADDRESS).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString()).isEmpty();

        Mailpit.Message message = mailpit.awaitMessages(1).getFirst();
        assertThat(message.subject()).isEqualTo("Your code to choose a new password");
        assertThat(message.text()).contains("signs you out on every device").doesNotContain("http");
        String token = JsonPath.read(verify(NEW_ADDRESS, "reset", Mailpit.codeIn(message), null, false).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.token");
        setPassword(token, "New passw0rd here!").andExpect(status().isNoContent());

        signIn(NEW_ADDRESS, "old password here").andExpect(status().isUnauthorized());
        signIn(NEW_ADDRESS, "New passw0rd here!").andExpect(status().isOk());
    }

    @Test
    void anUnknownAddressGetsTheIdenticalResponseAndNothingIsSentOrStored() throws Exception {
        existingStudent("known@strathmore.edu", "old password here");
        String known = requestReset("known@strathmore.edu").andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString();
        mailpit.awaitMessages(1);
        mailpit.deleteAll();
        jdbc.update("DELETE FROM account_codes");

        assertThat(requestReset("nobody@example.org").andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString())
                .isEqualTo(known).isEmpty();
        assertNothingStoredOrSent();
        // and a reset code never makes an account
        verify("nobody@example.org", "reset", "123456", NAME, true).andExpect(status().isBadRequest());
        assertThat(users.findByEmail("nobody@example.org")).isEmpty();
    }

    // ===== the set-password step both share ===================================================================

    @Test
    void aPasswordStepIsUsedOnceExpiresCannotBeForgedAndOnlyTheLatestWorks() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        String first = passwordStep();
        setPassword(first + "x", "New passw0rd here!").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(InvalidLinkException.MESSAGE));
        String second = passwordStep();
        setPassword(first, "New passw0rd here!").andExpect(status().isBadRequest());
        setPassword(second, "New passw0rd here!").andExpect(status().isNoContent());
        setPassword(second, "Second new passw0rd!").andExpect(status().isBadRequest());

        String third = passwordStep();
        jdbc.update("UPDATE password_tokens SET expires_at = now() - interval '1 second' WHERE used_at IS NULL");
        setPassword(third, "Third new passw0rd!").andExpect(status().isBadRequest());
        signIn(NEW_ADDRESS, "New passw0rd here!").andExpect(status().isOk());
        setPassword("not-a-real-token", "A good passw0rd!!").andExpect(status().isBadRequest());
    }

    @Test
    void aRefusedPasswordIsNamedByFieldAndTheSameStepThenWorks() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        String token = passwordStep();
        setPassword(token, "short").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("newPassword"));
        setPassword(token, "Password1!").andExpect(status().isBadRequest());
        setPassword(token, "Wanjiru.Kamau@gmail.com1A!").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("newPassword"));
        setPassword(token, "A good passw0rd!!").andExpect(status().isNoContent());
    }

    @Test
    void anOldShortPasswordStillSignsIn() throws Exception {
        existingStudent(NEW_ADDRESS, "eight ch");
        signIn(NEW_ADDRESS, "eight ch").andExpect(status().isOk());
    }

    // ===== limits, storage and logs ===========================================================================

    @Test
    void theSixthCodeForAnAddressWithinAnHourIsSilentlyNotSent() throws Exception {
        existingStudent(NEW_ADDRESS, "old password here");
        for (int i = 0; i < 5; i++) {
            requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        }
        mailpit.awaitMessages(5);

        assertThat(requestReset(NEW_ADDRESS).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString()).isEmpty();
        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        assertThat(mailpit.countAfterSettling()).isEqualTo(5);
        assertThat(codeRows()).isEqualTo(5);
    }

    @Test
    void theTwentyFirstCodeFromOneNetworkWithinAnHourIsSilentlyNotSentWhileAnotherNetworkIsServed() throws Exception {
        for (int i = 0; i < 21; i++) {
            mvc.perform(post("/api/auth/register").header(ClientOrigin.HEADER, "203.0.113.7").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Student\",\"email\":\"student" + i + "@example.org\",\"consentAccepted\":true}"))
                    .andExpect(status().isAccepted());
        }
        mailpit.awaitMessages(20);
        assertThat(mailpit.countAfterSettling()).isEqualTo(20);
        mvc.perform(post("/api/auth/register").header(ClientOrigin.HEADER, "203.0.113.8").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Student\",\"email\":\"another@example.org\",\"consentAccepted\":true}")).andExpect(status().isAccepted());
        mailpit.awaitMessages(21);
    }

    @Test
    void tooManyWrongTriesFromOneNetworkMustWaitAndAreToldHowLong() throws Exception {
        for (int i = 0; i < 30; i++) {
            mvc.perform(post("/api/auth/code/verify").header(ClientOrigin.HEADER, "203.0.113.9").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"guess" + i + "@example.org\",\"purpose\":\"register\",\"code\":\"123456\"}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/auth/code/verify").header(ClientOrigin.HEADER, "203.0.113.9").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"guess@example.org\",\"purpose\":\"register\",\"code\":\"123456\"}"))
                .andExpect(status().isTooManyRequests());
        // another network is not held up
        verify("guess@example.org", "register", "123456", NAME, true).andExpect(status().isBadRequest());
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void pastTheDailyLimitNothingIsSentAndNoCodeIsStored(CapturedOutput output) throws Exception {
        jdbc.update("INSERT INTO account_codes (address_hash, purpose, code_hash, created_at, expires_at, used_at) "
                + "SELECT md5(g::text), 'reset', md5(g::text), now() - interval '2 hours', now(), now() FROM generate_series(1, 80) g");
        existingStudent(NEW_ADDRESS, "old password here");

        requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        register(NAME, "brand.new@example.org", true).andExpect(status().isAccepted());

        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(codeRows()).isEqualTo(80);
        assertThat(output.getAll()).contains("The daily limit on account messages has been reached")
                .doesNotContain(NEW_ADDRESS).doesNotContain("brand.new@example.org");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void theStoredRowHoldsNeitherTheCodeNorTheAddressAndNothingSecretIsLogged(CapturedOutput output) throws Exception {
        register(NAME, NEW_ADDRESS, true).andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(1).getFirst());
        String row = jdbc.queryForObject("SELECT address_hash || ' ' || purpose || ' ' || code_hash FROM account_codes", String.class);
        assertThat(row).doesNotContain(code).doesNotContain(NEW_ADDRESS).doesNotContain("wanjiru");
        assertThat(jdbc.queryForObject("SELECT length(code_hash) FROM account_codes", Integer.class)).isEqualTo(64);
        // not a plain hash of the code either: the key is the server's
        assertThat(row).doesNotContain(SetPasswordTokens.hash(code));

        String token = JsonPath.read(verify(NEW_ADDRESS, "register", code, NAME, true).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(), "$.token");
        setPassword(token, "My first passw0rd!").andExpect(status().isNoContent());
        String stored = jdbc.queryForObject("SELECT token_hash FROM password_tokens", String.class);
        assertThat(stored).isEqualTo(SetPasswordTokens.hash(token)).isNotEqualTo(token).hasSize(64);
        assertThat(output.getAll()).doesNotContain(token).doesNotContain(stored).doesNotContain(NEW_ADDRESS).doesNotContain(NAME)
                .doesNotContain("My first passw0rd!").doesNotContain("code=" + code);
    }

    @Test
    void aMalformedRequestNamesTheField() throws Exception {
        requestReset("not-an-email").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("email"));
        verify(NEW_ADDRESS, "sign-in", "123456", NAME, true).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("purpose"));
    }

    // ===== helpers ============================================================================================

    /** A reset code proved for the existing student, as the set-password token it gives. */
    private String passwordStep() throws Exception {
        int before = mailpit.count();
        requestReset(NEW_ADDRESS).andExpect(status().isAccepted());
        String code = Mailpit.codeIn(mailpit.awaitMessages(before + 1).getFirst());
        return JsonPath.read(verify(NEW_ADDRESS, "reset", code, null, false).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(), "$.token");
    }

    private void assertNothingStoredOrSent() {
        assertThat(mailpit.countAfterSettling()).isZero();
        assertThat(codeRows()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_tokens", Integer.class)).isZero();
        assertThat(users.findByEmail(NEW_ADDRESS)).isEmpty();
    }

    private int codeRows() {
        return jdbc.queryForObject("SELECT count(*) FROM account_codes", Integer.class);
    }

    private User existingStudent(String email, String password) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(password));
        return users.save(student);
    }

    private ResultActions register(String name, String email, boolean consent) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"consentAccepted\":" + consent + "}"));
    }

    private ResultActions requestReset(String email) throws Exception {
        return mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"));
    }

    private ResultActions verify(String email, String purpose, String code, String name, boolean consent) throws Exception {
        return mvc.perform(post("/api/auth/code/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"purpose\":\"" + purpose + "\",\"code\":\"" + code + "\""
                        + (name == null ? "" : ",\"name\":\"" + name + "\"") + ",\"consentAccepted\":" + consent + "}"));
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
