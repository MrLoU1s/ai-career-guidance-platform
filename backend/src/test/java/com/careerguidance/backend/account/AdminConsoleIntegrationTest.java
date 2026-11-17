package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.careerguidance.backend.Mailpit;
import com.careerguidance.backend.MailpitTestcontainersConfiguration;
import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Decision 154: the administrator's console, end to end through the security chain against a real database. The numbers for today, the
 * sign-up switch that works without a restart, the record of what administrators did, the gap log and the usage by account. Every one is
 * refused to a student and an anonymous caller, and none returns anything a student wrote.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ PostgresTestcontainersConfiguration.class, MailpitTestcontainersConfiguration.class })
class AdminConsoleIntegrationTest {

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

    @Autowired
    private Mailpit mailpit;

    /** The app's own clock: the day it counts tokens and accounts by is the day in its zone, not the test JVM's. */
    @Autowired
    private java.time.Clock clock;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE admin_actions RESTART IDENTITY");
        jdbc.execute("TRUNCATE account_codes");
        jdbc.execute("TRUNCATE llm_usage");
        jdbc.execute("TRUNCATE gap_log");
        jdbc.execute("TRUNCATE app_settings");
        bootstrap.run(null);
        mailpit.deleteAll();
    }

    @Test
    void everyConsoleEndpointRefusesAStudentAndAnAnonymousCaller() throws Exception {
        existingStudent("student@strathmore.edu");
        String studentToken = signIn("student@strathmore.edu", PASSWORD);

        List<MockHttpServletRequestBuilder> requests = List.of(
                get("/api/admin/overview"),
                get("/api/admin/actions"),
                get("/api/admin/gaps"),
                get("/api/admin/usage"),
                put("/api/admin/settings/sign-up").contentType(MediaType.APPLICATION_JSON).content("{\"open\":false}"));
        for (var request : requests) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        for (var request : requests) {
            mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)).andExpect(status().isForbidden());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_settings", Integer.class)).isZero();
    }

    @Test
    void theOverviewCountsAccountsTokensAndMessagesForToday() throws Exception {
        User one = existingStudent("one@strathmore.edu");
        User two = existingStudent("two@strathmore.edu");
        User old = existingStudent("old@strathmore.edu");
        jdbc.update("UPDATE users SET created_at = now() - interval '10 days' WHERE user_id = ?", old.getId());
        User off = existingStudent("off@strathmore.edu");
        off.deactivate();
        users.save(off);
        User waiting = users.save(User.newStudent("waiting@strathmore.edu", Instant.now()));
        User leaving = existingStudent("leaving@strathmore.edu");
        jdbc.update("UPDATE users SET deletion_due_at = now() + interval '3 days' WHERE user_id = ?", leaving.getId());
        LocalDate today = LocalDate.now(clock);
        usage(today, one.getId(), "chat", 100, 50);
        usage(today, two.getId(), "coaching", 1000, 500);
        usage(today.minusDays(1), two.getId(), "chat", 7000, 7000);
        jdbc.update("INSERT INTO account_codes (address_hash, purpose, code_hash, created_at, expires_at, used_at) "
                + "SELECT md5(g::text), 'reset', md5(g::text), now() - interval '1 hour', now(), now() FROM generate_series(1, 3) g");

        asAdmin(get("/api/admin/overview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts.total").value(7))
                .andExpect(jsonPath("$.accounts.students").value(6))
                .andExpect(jsonPath("$.accounts.newToday").value(5))
                .andExpect(jsonPath("$.accounts.newLast7Days").value(5))
                .andExpect(jsonPath("$.accounts.pendingDeletion").value(1))
                .andExpect(jsonPath("$.accounts.deactivated").value(1))
                .andExpect(jsonPath("$.accounts.waitingForPassword").value(1))
                .andExpect(jsonPath("$.tokens.usedToday").value(1650))
                .andExpect(jsonPath("$.tokens.callsToday").value(2))
                .andExpect(jsonPath("$.tokens.dailyBudget").isNumber())
                .andExpect(jsonPath("$.tokens.perStudentBudget").isNumber())
                .andExpect(jsonPath("$.emails.sentLastDay").value(3))
                .andExpect(jsonPath("$.emails.limit").isNumber())
                .andExpect(jsonPath("$.signUp.open").value(true))
                .andExpect(jsonPath("$.signUp.setHere").value(false))
                .andExpect(jsonPath("$.versions.consent").value(User.CONSENT_VERSION))
                // the trend: seven days, today last, with the tokens of that day and the students made on it
                .andExpect(jsonPath("$.trend.length()").value(7))
                .andExpect(jsonPath("$.trend[6].tokens").value(1650))
                .andExpect(jsonPath("$.trend[5].tokens").value(14000))
                .andExpect(jsonPath("$.trend[6].newAccounts").value(5))
                .andExpect(jsonPath("$.trend[0].tokens").value(0));
        assertThat(waiting.getId()).isNotNull();
    }

    @Test
    void signUpCanBeClosedAndOpenedWithoutARestartAndEachChangeIsRecorded() throws Exception {
        asAdmin(put("/api/admin/settings/sign-up").contentType(MediaType.APPLICATION_JSON).content("{\"open\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.open").value(false)).andExpect(jsonPath("$.setHere").value(true));

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"New Student\",\"email\":\"new.student@strathmore.edu\",\"consentAccepted\":true}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(mailpit.countAfterSettling()).isZero();
        // people who already have accounts still sign in
        existingStudent("kept@strathmore.edu");
        mvc.perform(login("kept@strathmore.edu", PASSWORD)).andExpect(status().isOk());

        asAdmin(put("/api/admin/settings/sign-up").contentType(MediaType.APPLICATION_JSON).content("{\"open\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.open").value(true));
        asAdmin(put("/api/admin/settings/sign-up").contentType(MediaType.APPLICATION_JSON).content("{\"open\":true}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"New Student\",\"email\":\"new.student@strathmore.edu\",\"consentAccepted\":true}"))
                .andExpect(status().isAccepted());

        assertThat(jdbc.queryForList("SELECT action FROM admin_actions WHERE action LIKE 'SIGN_UP%' ORDER BY id", String.class))
                .containsExactly("SIGN_UP_PAUSED", "SIGN_UP_RESUMED");
    }

    @Test
    void theRecordIsReadableCarriesReasonsAndSignInsAndHoldsNoAddress() throws Exception {
        User student = existingStudent("student@strathmore.edu");
        long adminId = users.findByEmail(ADMIN_EMAIL).orElseThrow().getId();
        mvc.perform(login(ADMIN_EMAIL, "not the password")).andExpect(status().isUnauthorized());
        mvc.perform(login("student@strathmore.edu", "not the password")).andExpect(status().isUnauthorized());
        // the failed try is recorded off the response path, so give it a moment
        for (int wait = 0; wait < 50 && jdbc.queryForObject("SELECT count(*) FROM admin_actions WHERE action = 'ADMIN_SIGN_IN_FAILED'",
                Integer.class) == 0; wait++) {
            Thread.sleep(100);
        }
        asAdmin(post("/api/admin/accounts/" + student.getId() + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"abuse\"}")).andExpect(status().isOk());

        MvcResult result = asAdmin(get("/api/admin/actions")).andExpect(status().isOk()).andReturn();
        String body = result.getResponse().getContentAsString();
        List<String> actions = JsonPath.read(body, "$.actions[*].action");
        // newest first: the deactivation, the sign-in that made its token, the failed try at the administrator's account
        assertThat(actions).startsWith("ADMIN_SIGN_IN", "DEACTIVATE");
        assertThat(actions).contains("ADMIN_SIGN_IN_FAILED");
        // a failed try at a student's account is not an administrator action
        assertThat(actions).doesNotContain("STUDENT_SIGN_IN_FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_actions WHERE action = 'ADMIN_SIGN_IN_FAILED' AND admin_id = ?",
                Integer.class, adminId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_actions", Integer.class)).isEqualTo(
                ((List<?>) JsonPath.read(body, "$.actions")).size());
        assertThat(body).doesNotContain("student@strathmore.edu").doesNotContain(ADMIN_EMAIL).doesNotContain("not the password");
        List<Map<String, Object>> deactivations = JsonPath.read(body, "$.actions[?(@.action=='DEACTIVATE')]");
        Map<String, Object> deactivation = deactivations.getFirst();
        assertThat(deactivation.get("reason")).isEqualTo("ABUSE");
        assertThat(((Number) deactivation.get("targetId")).longValue()).isEqualTo(student.getId());
        assertThat(deactivation.keySet()).isEqualTo(Set.of("id", "at", "adminId", "action", "targetId", "count", "reason", "outcome"));

        asAdmin(get("/api/admin/actions?action=deactivate")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(1)).andExpect(jsonPath("$.actions[0].action").value("DEACTIVATE"));
    }

    @Test
    void theGapLogIsSummedByKindAndTopicOverTheDaysAsked() throws Exception {
        LocalDate today = LocalDate.now(clock);
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) VALUES (?, 'NOT_COVERED', 'fees', '0.48.0', 4)", today);
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) VALUES (?, 'NOT_COVERED', 'fees', '0.48.0', 3)",
                today.minusDays(2));
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) VALUES (?, 'DIRECTION', 'data engineer', '1.2.0', 5)", today);
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) VALUES (?, 'UNHELPFUL', 'cv', '0.48.0', 9)",
                today.minusDays(40));

        MvcResult week = asAdmin(get("/api/admin/gaps?days=7")).andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(7))
                .andExpect(jsonPath("$.totals.NOT_COVERED").value(7))
                .andExpect(jsonPath("$.totals.DIRECTION").value(5))
                .andExpect(jsonPath("$.totals.UNHELPFUL").doesNotExist())
                .andReturn();
        List<String> topics = JsonPath.read(week.getResponse().getContentAsString(), "$.rows[*].topic");
        assertThat(topics).containsExactly("fees", "data engineer");
        assertThat((Integer) JsonPath.read(week.getResponse().getContentAsString(), "$.rows[0].daysSeen")).isEqualTo(2);

        asAdmin(get("/api/admin/gaps?days=90")).andExpect(status().isOk()).andExpect(jsonPath("$.totals.UNHELPFUL").value(9));
    }

    @Test
    void usageListsEveryAccountAndCanBeSortedFilteredAndSearched() throws Exception {
        long perStudent = ((Number) JsonPath.read(asAdmin(get("/api/admin/overview")).andReturn().getResponse().getContentAsString(),
                "$.tokens.perStudentBudget")).longValue();
        User heavy = existingStudent("heavy@strathmore.edu");
        User light = existingStudent("light@strathmore.edu");
        User quiet = existingStudent("quiet@strathmore.edu");
        User leaver = existingStudent("leaver@strathmore.edu");
        LocalDate today = LocalDate.now(clock);
        usage(today, heavy.getId(), "chat", (int) (perStudent / 2), 10);
        usage(today, light.getId(), "coaching", 1000, 500);
        usage(today, light.getId(), "chat", 100, 50);
        usage(today.minusDays(3), quiet.getId(), "interview", 400, 100);
        usage(today, leaver.getId(), "chat", 10, 10);
        jdbc.update("DELETE FROM users WHERE user_id = ?", leaver.getId());
        usage(today, null, "background", 1, 1);

        MvcResult all = asAdmin(get("/api/admin/usage?days=7")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(3))
                .andExpect(jsonPath("$.perStudentBudget").value(perStudent))
                .andExpect(jsonPath("$.withoutAnAccount").value(22))
                .andReturn();
        String body = all.getResponse().getContentAsString();
        List<String> order = JsonPath.read(body, "$.rows[*].email");
        assertThat(order).containsExactly("heavy@strathmore.edu", "light@strathmore.edu", "quiet@strathmore.edu");
        List<Map<String, Object>> lightRows = JsonPath.read(body, "$.rows[?(@.email=='light@strathmore.edu')]");
        Map<String, Object> lightRow = lightRows.getFirst();
        assertThat(lightRow.keySet()).isEqualTo(Set.of("userId", "email", "active", "isNew", "today", "inRange", "calls", "byUse"));
        assertThat(((Number) lightRow.get("today")).longValue()).isEqualTo(1650);
        assertThat(((Number) lightRow.get("calls")).longValue()).isEqualTo(2);
        assertThat(((Map<?, ?>) lightRow.get("byUse")).get("coaching")).isEqualTo(1500);
        assertThat(((Map<?, ?>) lightRow.get("byUse")).get("chat")).isEqualTo(150);

        // over half the day's allowance, only the heavy one
        assertThat((List<String>) JsonPath.read(asAdmin(get("/api/admin/usage?filter=half")).andReturn().getResponse()
                .getContentAsString(), "$.rows[*].email")).containsExactly("heavy@strathmore.edu");
        // a kind: only those who used it
        assertThat((List<String>) JsonPath.read(asAdmin(get("/api/admin/usage?use=coaching")).andReturn().getResponse()
                .getContentAsString(), "$.rows[?(@.calls > 0)].email")).containsExactly("light@strathmore.edu");
        // the range matters: the quiet account's only call was three days ago
        assertThat((List<String>) JsonPath.read(asAdmin(get("/api/admin/usage?days=1&filter=used")).andReturn().getResponse()
                .getContentAsString(), "$.rows[*].email")).containsExactlyInAnyOrder("heavy@strathmore.edu", "light@strathmore.edu");
        // sorted by address, and by a column this request may not name falls back to today's tokens
        assertThat((List<String>) JsonPath.read(asAdmin(get("/api/admin/usage?sort=email&dir=asc")).andReturn().getResponse()
                .getContentAsString(), "$.rows[*].email")).containsExactly("heavy@strathmore.edu", "light@strathmore.edu", "quiet@strathmore.edu");
        asAdmin(get("/api/admin/usage?sort=password_hash;drop")).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].email")
                .value("heavy@strathmore.edu"));
        asAdmin(get("/api/admin/usage?q=LIGHT")).andExpect(status().isOk()).andExpect(jsonPath("$.matching").value(1));
        asAdmin(get("/api/admin/usage?use=chat%27%3B%20DROP%20TABLE%20users")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(4);
    }

    // ===== helpers ============================================================================================

    private void usage(LocalDate day, Long userId, String use, int in, int out) {
        jdbc.update("INSERT INTO llm_usage (day, user_id, use, model, tokens_in, tokens_cached, tokens_out) VALUES (?, ?, ?, 'test', ?, 0, ?)",
                java.sql.Date.valueOf(day), userId, use, in, out);
    }

    private User existingStudent(String email) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        return users.save(student);
    }

    private ResultActions asAdmin(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + signIn(ADMIN_EMAIL, ADMIN_PASSWORD)));
    }

    private static MockHttpServletRequestBuilder login(String email, String password) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private String signIn(String email, String password) throws Exception {
        MvcResult result = mvc.perform(login(email, password)).andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }
}
