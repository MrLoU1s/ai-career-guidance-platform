package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.account.AdminPersonalDataService;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The anonymous Strathmore pilot of the interest check (Decision 89(d), (i)), with the server's setting switched on. A row is written
 * only when the student ticked the box; it holds a random key, the Monday of the week, the instrument, the 30 answers and the card
 * answers by identifier, and nothing that leads to an account, an exact time or a career tick; a flat profile writes none; FR-10's purge
 * of every student empties the table, which the account cascade cannot, because no row says whose it is. (With the setting off, the
 * default, the box is not offered and a ticked one is ignored: {@link InterestPilotOffIntegrationTest}.)
 */
@SpringBootTest(properties = "app.interest.pilot.enabled=true")
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class InterestPilotIntegrationTest {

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
    private CareersImporter importer;
    @Autowired
    private InterestItems instrument;
    @Autowired
    private TaskCards taskCards;
    @Autowired
    private AdminPersonalDataService personalData;

    private String amara;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE interest_pilot_responses");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
    }

    private String payload(int perTypeInvestigative, String cardId, int cardAnswer, boolean pilot) {
        List<Integer> answers = new ArrayList<>();
        for (InterestItems.Item item : instrument.items()) {
            answers.add(item.type() == InterestType.INVESTIGATIVE ? perTypeInvestigative : 1);
        }
        return "{\"answers\": " + answers + ", \"cards\": [{\"id\": \"" + cardId + "\", \"answer\": " + cardAnswer + "}], "
                + "\"titles\": [], \"pilot\": " + pilot + "}";
    }

    private ResultActions save(String body) throws Exception {
        return mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String firstCard() {
        return taskCards.ofUnitGroup(taskCards.unitGroups().stream().sorted().findFirst().orElseThrow()).cardId();
    }

    @Test
    void theCheckOffersTheBoxOnlyBecauseTheServerSettingIsOn() throws Exception {
        mvc.perform(get("/api/interests/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pilotEnabled").value(true));
    }

    @Test
    void aTickedBoxWritesOneAnonymousRowAndAnUntickedOneWritesNone() throws Exception {
        save(payload(4, firstCard(), 1, false)).andExpect(status().isOk());
        assertThat(rows()).isZero();

        save(payload(4, firstCard(), 1, true)).andExpect(status().isOk());

        assertThat(rows()).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM interest_pilot_responses");
        // exactly the columns of Decision 89(d): a random key, the week, the instrument, the 30 answers, the card answers
        assertThat(row.keySet()).containsExactlyInAnyOrder("response_id", "collected_week", "instrument", "item_answers", "card_answers");
        assertThat(row.get("instrument")).isEqualTo("mini-ip");
        assertThat(row.get("response_id")).isNotNull();
        // the card answers are by card identifier, and the 30 answers are the ones sent, in order
        assertThat(JsonPath.<Integer>read(row.get("card_answers").toString(), "$." + firstCard())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT cardinality(item_answers) FROM interest_pilot_responses", Integer.class)).isEqualTo(30);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_pilot_responses, unnest(item_answers) AS answer WHERE answer = 4",
                Long.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_pilot_responses, unnest(item_answers) AS answer WHERE answer = 1",
                Long.class)).isEqualTo(25);
    }

    @Test
    void theRowHoldsOnlyTheMondayOfTheWeekAndNoUserAndNoCareerTick() throws Exception {
        String cloudCareer = jdbc.queryForObject("SELECT career_id FROM career_records WHERE status = 'active' ORDER BY career_id LIMIT 1",
                String.class);
        String group = jdbc.queryForObject("SELECT substr(kesco_code, 1, 4) FROM career_records WHERE career_id = ?", String.class,
                cloudCareer);
        List<Integer> answers = new ArrayList<>();
        instrument.items().forEach(item -> answers.add(item.type() == InterestType.INVESTIGATIVE ? 4 : 1));

        save("{\"answers\": " + answers + ", \"cards\": [], \"titles\": [{\"unitGroup\": \"" + group + "\", \"careers\": [\""
                + cloudCareer + "\"]}], \"pilot\": true}").andExpect(status().isOk());

        LocalDate week = jdbc.queryForObject("SELECT collected_week FROM interest_pilot_responses", LocalDate.class);
        assertThat(week.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(week).isBeforeOrEqualTo(LocalDate.ofInstant(Instant.now(), ZoneOffset.UTC));
        assertThat(week).isAfter(LocalDate.ofInstant(Instant.now(), ZoneOffset.UTC).minusDays(7));
        // nothing in the row names the student, a time finer than the week, or the career that was ticked
        String everything = jdbc.queryForMap("SELECT * FROM interest_pilot_responses").toString();
        assertThat(everything).doesNotContain(cloudCareer).doesNotContain("amara");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'interest_pilot_responses' "
                + "AND column_name IN ('user_id', 'taken_at', 'created_at')", Long.class)).isZero();
    }

    @Test
    void aFlatProfileWritesNoRowEvenWithTheBoxTicked() throws Exception {
        List<Integer> flat = new ArrayList<>();
        instrument.items().forEach(item -> flat.add(2));

        save("{\"answers\": " + flat + ", \"cards\": [], \"titles\": [], \"pilot\": true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(false));

        assertThat(rows()).isZero();
    }

    @Test
    void aRefusedSaveWritesNoRowEvenWithTheBoxTicked() throws Exception {
        save(payload(4, "TC0000", 1, true)).andExpect(status().isBadRequest());

        assertThat(rows()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_results", Long.class)).isZero();
    }

    @Test
    void thePurgeOfEveryStudentEmptiesBothNewTablesAndAnythingFewerDoesNot() throws Exception {
        save(payload(4, firstCard(), 1, true)).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_cards", Long.class)).isEqualTo(1);

        // deleting one student cannot find an anonymous row, so it stays; their cards go with the account
        personalData.deleteStudent(jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_cards", Long.class)).isZero();
        assertThat(rows()).isEqualTo(1);

        // the purge of every student empties the table too
        studentToken("bola@strathmore.edu");
        personalData.purgeStudents(1);
        assertThat(rows()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_cards", Long.class)).isZero();
    }

    @Test
    void aPurgeWhoseCountIsWrongRollsBackAndLeavesTheTable() throws Exception {
        save(payload(4, firstCard(), 1, true)).andExpect(status().isOk());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> personalData.purgeStudents(5)).isNotNull();

        assertThat(rows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT'", Long.class)).isEqualTo(1);
    }

    private long rows() {
        return jdbc.queryForObject("SELECT count(*) FROM interest_pilot_responses", Long.class);
    }

    private String studentToken(String email) throws Exception {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"student-password\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
