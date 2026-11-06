package com.careerguidance.backend.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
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
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.auth.TokenService;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * Decision 90 on a real PostgreSQL: the usage record and the budgets (item 1.5), and the consent version with its gate (item 1.8).
 * No model is called; the ledger and the gate are the real beans.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class LlmUsageIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private UsageLedger ledger;

    @Autowired
    private ConsentGate gate;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private AdministratorBootstrap bootstrap;

    @Autowired
    private LlmProperties settings;

    private User amara;
    private User wanjiru;

    @BeforeEach
    void freshAccounts() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE llm_usage");
        bootstrap.run(null);
        amara = users.save(User.newStudent("amara@strathmore.edu", Instant.now()));
        wanjiru = users.save(User.newStudent("wanjiru@strathmore.edu", Instant.now()));
    }

    // ===== usage rows (item 1.5) ==========================================================================

    @Test
    void aFinishedCallIsRecordedWithItsDayItsStudentItsUseItsModelAndItsTokensAndNothingElse() {
        ledger.record(amara.getId(), LlmUse.CHAT, "chat-model", 4152, 4012, 403);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM llm_usage");

        assertThat(row).containsEntry("user_id", amara.getId()).containsEntry("use", "chat")
                .containsEntry("model", "chat-model").containsEntry("tokens_in", 4152).containsEntry("tokens_cached", 4012)
                .containsEntry("tokens_out", 403);
        assertThat(row.get("day")).hasToString(LocalDate.now(java.time.ZoneOffset.UTC).toString());
        // no column can hold text: the record is counts, a name for the use and the model
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'llm_usage'", String.class))
                .containsExactlyInAnyOrder("llm_usage_id", "day", "user_id", "use", "model", "tokens_in", "tokens_cached", "tokens_out",
                        "created_at", "estimated");
    }

    @Test
    void aStudentUnderTheirBudgetIsAdmittedAndOneAtItIsRefusedWithAPlainMessage() {
        ledger.record(amara.getId(), LlmUse.CHAT, "m", 100_000, 0, 20_000);
        assertThatCode(() -> ledger.checkBudget(amara.getId())).doesNotThrowAnyException();

        ledger.record(amara.getId(), LlmUse.COACHING, "m", 250_000, 0, 30_000);

        assertThatThrownBy(() -> ledger.checkBudget(amara.getId())).isInstanceOf(BudgetReachedException.class)
                .hasMessage("You have reached today's limit for the assistant. It starts again tomorrow.")
                .satisfies(e -> assertThat(((BudgetReachedException) e).isStudentBudget()).isTrue());
        // another student is not touched by it
        assertThatCode(() -> ledger.checkBudget(wanjiru.getId())).doesNotThrowAnyException();
    }

    @Test
    void yesterdaysTokensDoNotCountAgainstTodaysBudget() {
        jdbc.update("INSERT INTO llm_usage (day, user_id, use, model, tokens_in, tokens_cached, tokens_out) VALUES (?, ?, 'chat', 'm', ?, 0, 0)",
                LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1), amara.getId(), settings.budget().perStudentDailyTokens() * 2);

        assertThatCode(() -> ledger.checkBudget(amara.getId())).doesNotThrowAnyException();
    }

    @Test
    void thePlatformsOwnBudgetStopsEveryoneIncludingACallForNobody() {
        ledger.record(null, LlmUse.BACKGROUND, "m", (int) settings.budget().globalDailyTokens(), 0, 0);

        assertThatThrownBy(() -> ledger.checkBudget(wanjiru.getId())).isInstanceOf(BudgetReachedException.class)
                .hasMessage("The assistant has reached its limit for today. Please try again tomorrow.")
                .satisfies(e -> assertThat(((BudgetReachedException) e).isStudentBudget()).isFalse());
        assertThatThrownBy(() -> ledger.checkBudget(null)).isInstanceOf(BudgetReachedException.class);
    }

    @Test
    void deletingAStudentCutsTheLinkAndKeepsTheCostRecord() {
        ledger.record(amara.getId(), LlmUse.CHAT, "m", 10, 0, 5);

        jdbc.update("DELETE FROM users WHERE user_id = ?", amara.getId());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_usage", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT user_id FROM llm_usage", Long.class)).isNull();
    }

    // ===== consent version (item 1.8) =====================================================================

    @Test
    void anAccountCreatedNowIsAtTheCurrentVersionAndAnOlderOneIsNot() {
        assertThat(users.findById(amara.getId()).orElseThrow().getConsentVersion()).isEqualTo(User.CONSENT_VERSION);

        jdbc.update("INSERT INTO users (email, role, active, token_version, consented_at) VALUES ('old@strathmore.edu', 'STUDENT', true, 0, now())");

        assertThat(jdbc.queryForObject("SELECT consent_version FROM users WHERE email = 'old@strathmore.edu'", Integer.class))
                .as("an account made before version 2 is at version 1, so it is asked again").isEqualTo(1);
    }

    @Test
    void theGateRefusesAStudentOnAnOlderStatementAndAdmitsOneOnTheCurrentAndAnAdministrator() {
        jdbc.update("UPDATE users SET consent_version = 1 WHERE user_id = ?", amara.getId());
        Long admin = jdbc.queryForObject("SELECT user_id FROM users WHERE role = 'ADMINISTRATOR'", Long.class);

        assertThatThrownBy(() -> gate.require(amara.getId())).isInstanceOf(ConsentRequiredException.class);
        assertThatCode(() -> gate.require(wanjiru.getId())).doesNotThrowAnyException();
        assertThatCode(() -> gate.require(admin)).doesNotThrowAnyException();
        assertThatThrownBy(() -> gate.require(999_999L)).as("an unknown account is refused like an unconsented one")
                .isInstanceOf(ConsentRequiredException.class);
    }

    @Test
    void theStatusSaysWhetherTheCallerHasAgreedAndAgreeingRecordsItForTheCallerOnly() throws Exception {
        jdbc.update("UPDATE users SET consent_version = 1, consented_at = now() - interval '30 days' WHERE user_id IN (?, ?)",
                amara.getId(), wanjiru.getId());

        mvc.perform(get("/api/account/consent").header(HttpHeaders.AUTHORIZATION, bearer(amara)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(User.CONSENT_VERSION))
                .andExpect(jsonPath("$.agreed").value(false))
                // which version the account last agreed to, so the screen can say what changed since (Decision 126)
                .andExpect(jsonPath("$.agreedVersion").value(1));

        mvc.perform(post("/api/account/consent").header(HttpHeaders.AUTHORIZATION, bearer(amara))
                .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\": true}")).andExpect(status().isNoContent());

        mvc.perform(get("/api/account/consent").header(HttpHeaders.AUTHORIZATION, bearer(amara)))
                .andExpect(jsonPath("$.agreed").value(true)).andExpect(jsonPath("$.agreedVersion").value(User.CONSENT_VERSION));
        assertThat(jdbc.queryForObject("SELECT consented_at > now() - interval '1 minute' FROM users WHERE user_id = ?", Boolean.class,
                amara.getId())).isTrue();
        assertThatCode(() -> gate.require(amara.getId())).doesNotThrowAnyException();
        // the other student's answer is still the old one
        assertThatThrownBy(() -> gate.require(wanjiru.getId())).isInstanceOf(ConsentRequiredException.class);
        mvc.perform(get("/api/account/consent").header(HttpHeaders.AUTHORIZATION, bearer(wanjiru)))
                .andExpect(jsonPath("$.agreed").value(false));
    }

    @Test
    void agreementIsNotRecordedWithoutAnExplicitYes() throws Exception {
        jdbc.update("UPDATE users SET consent_version = 1 WHERE user_id = ?", amara.getId());

        mvc.perform(post("/api/account/consent").header(HttpHeaders.AUTHORIZATION, bearer(amara))
                .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\": false}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/account/consent").header(HttpHeaders.AUTHORIZATION, bearer(amara))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT consent_version FROM users WHERE user_id = ?", Integer.class, amara.getId())).isEqualTo(1);
    }

    @Test
    void theConsentEndpointsAreForASignedInStudentOnly() throws Exception {
        Long admin = jdbc.queryForObject("SELECT user_id FROM users WHERE role = 'ADMINISTRATOR'", Long.class);

        mvc.perform(get("/api/account/consent")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/account/consent").contentType(MediaType.APPLICATION_JSON).content("{\"accepted\": true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/account/consent").header(HttpHeaders.AUTHORIZATION, "Bearer " + mint(admin, Role.ADMINISTRATOR)))
                .andExpect(status().isForbidden());
    }

    private String bearer(User user) {
        return "Bearer " + mint(user.getId(), Role.STUDENT);
    }

    private String mint(Long userId, Role role) {
        Instant now = Instant.now();
        int version = jdbc.queryForObject("SELECT token_version FROM users WHERE user_id = ?", Integer.class, userId);
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(String.valueOf(userId)).issuedAt(now).expiresAt(now.plusSeconds(600))
                .claim(TokenService.ROLE_CLAIM, role.name()).claim(TokenService.VERSION_CLAIM, version).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
