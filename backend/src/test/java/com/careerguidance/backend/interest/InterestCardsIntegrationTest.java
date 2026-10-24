package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.assistant.StudentContext;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/**
 * The second part of the interest check (Decision 89), through the real security filter chain and a real PostgreSQL: the cards are
 * chosen one at a time and the choosing stores and logs nothing; a finished check saves the six sums with the card answers and the
 * ticks in one step; the list is re-ordered by them and its reasons quote the tasks; and the privacy cases hold: a student's cards
 * are read by nobody else, an administrator is refused every call, deleting the result or the account deletes the cards, a card or a
 * tick the check does not offer is refused with nothing changed, and no card reaches what the language model is given.
 *
 * <p>The profile used throughout answers like a student who likes organising and analysing computer systems. On the real careers the
 * cloud careers share one unit group, so a Yes to that group's task has more careers than Decision 78's cap lets into a list and a
 * title card follows; if the careers dataset changes that, this is the test to revisit.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import(PostgresTestcontainersConfiguration.class)
class InterestCardsIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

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
    private StudentContext context;

    private String amara;
    private String bola;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
    }

    // ===== the two students' answers ===============================================================================

    private List<Integer> answers(int... perType) {
        List<Integer> list = new ArrayList<>();
        for (InterestItems.Item item : instrument.items()) {
            list.add(perType[item.type().ordinal()]);
        }
        return list;
    }

    /** Computer systems and organising: Realistic 2, Investigative 3, Artistic 0, Social 0, Enterprising 1, Conventional 4. */
    private List<Integer> ict() {
        return answers(2, 3, 0, 0, 1, 4);
    }

    private List<Integer> helper() {
        return answers(1, 0, 3, 4, 2, 0);
    }

    private static Map<String, Object> card(String id, int answer) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("id", id);
        card.put("answer", answer);
        return card;
    }

    private static Map<String, Object> title(String unitGroup, String... careers) {
        Map<String, Object> title = new LinkedHashMap<>();
        title.put("unitGroup", unitGroup);
        title.put("careers", List.of(careers));
        return title;
    }

    private String body(List<Integer> answers, List<Map<String, Object>> cards, List<Map<String, Object>> titles, Boolean finish,
            Boolean pilot) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answers", answers);
        body.put("cards", cards);
        body.put("titles", titles);
        if (finish != null) {
            body.put("finish", finish);
        }
        if (pilot != null) {
            body.put("pilot", pilot);
        }
        return JSON.writeValueAsString(body);
    }

    /** What the student has done by the end of the second part. */
    private record Walk(List<Map<String, Object>> cards, List<Map<String, Object>> titles, List<String> texts, List<String> titleCareers) {
    }

    /**
     * Follows the server's cards the way the screen does, answering each task card Yes and ticking, on a title card, the career at
     * {@code tick} (none if negative), until the server says it is done.
     */
    private Walk walk(String token, List<Integer> answers, int tick) throws Exception {
        List<Map<String, Object>> cards = new ArrayList<>();
        List<Map<String, Object>> titles = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        List<String> titleCareers = new ArrayList<>();
        for (int guard = 0; guard < 20; guard++) {
            String next = cards(token, body(answers, cards, titles, false, null)).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString();
            String kind = JsonPath.read(next, "$.next");
            if (kind.equals("task")) {
                cards.add(card(JsonPath.read(next, "$.card.id"), 1));
                texts.add(JsonPath.read(next, "$.card.text"));
            } else if (kind.equals("title")) {
                List<String> offered = JsonPath.read(next, "$.title.careers[*].careerId");
                titleCareers.addAll(offered);
                titles.add(tick < 0 ? title(JsonPath.read(next, "$.title.unitGroup")) : title(JsonPath.read(next, "$.title.unitGroup"),
                        offered.get(tick)));
            } else {
                return new Walk(cards, titles, texts, titleCareers);
            }
        }
        throw new AssertionError("the second part did not end");
    }

    // ===== choosing the cards stores and logs nothing =============================================================

    @Test
    void choosingACardStoresNothingAndLogsNothing(CapturedOutput output) throws Exception {
        long before = rows();

        String first = cards(amara, body(ict(), List.of(), List.of(), null, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.next").value("task")).andReturn().getResponse().getContentAsString();
        String text = JsonPath.read(first, "$.card.text");
        Map<String, Object> top = JsonPath.read(first, "$");
        cards(amara, body(ict(), List.of(card(JsonPath.read(first, "$.card.id"), 1)), List.of(), null, null)).andExpect(status().isOk());

        // the card is its id and its words and nothing about why it was chosen, and no row was written anywhere
        assertThat(top.keySet()).containsExactlyInAnyOrder("next", "card", "title");
        assertThat(top.get("title")).isNull();
        assertThat(JsonPath.<Map<String, Object>>read(first, "$.card").keySet()).containsExactlyInAnyOrder("id", "text");
        assertThat(rows()).isEqualTo(before);
        assertThat(output.getAll()).doesNotContain(text);
    }

    @Test
    void theFirstCardIsTheTaskOfTheHighestCareerAndFinishNowEndsThePartAtOnce() throws Exception {
        String first = cards(amara, body(ict(), List.of(), List.of(), null, null)).andReturn().getResponse().getContentAsString();

        assertThat(taskCards.byId(JsonPath.<String>read(first, "$.card.id")).text()).isEqualTo(JsonPath.<String>read(first, "$.card.text"));
        cards(amara, body(ict(), List.of(), List.of(), true, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.next").value("done")).andExpect(jsonPath("$.card").doesNotExist());
    }

    @Test
    void aFlatProfileGetsNoCardsAndSavesNothing() throws Exception {
        List<Integer> flat = answers(2, 2, 2, 2, 2, 2);
        String firstCard = taskCards.unitGroups().stream().sorted().map(g -> taskCards.ofUnitGroup(g).cardId()).findFirst().orElseThrow();

        cards(amara, body(flat, List.of(), List.of(), null, null)).andExpect(jsonPath("$.next").value("done"));
        save(amara, body(flat, List.of(card(firstCard, 1)), List.of(), null, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(false));

        assertThat(count("interest_results")).isZero();
        assertThat(count("interest_cards")).isZero();
    }

    // ===== saving, listing and reading back =======================================================================

    @Test
    void answersCardsAndTicksGoInAndTheListComesOutReOrderedWithTheTasksInItsReasons() throws Exception {
        Walk walked = walk(amara, ict(), 1);
        assertThat(walked.cards()).hasSizeBetween(3, 8);
        assertThat(walked.titles()).hasSizeBetween(1, 2);
        // the title card lists the careers of one unit group, more than the cap of two, and the second of them is the one ticked
        List<String> ticked = (List<String>) walked.titles().get(0).get("careers");
        assertThat(walked.titleCareers().size()).isGreaterThan(2);
        assertThat(ticked).containsExactly(walked.titleCareers().get(1));

        // the list without any card, for comparison
        save(bola, body(ict(), List.of(), List.of(), null, null)).andExpect(status().isOk());
        List<String> plain = ids(linked(bola));

        save(amara, body(ict(), walked.cards(), walked.titles(), null, null)).andExpect(status().isOk());
        String listing = linked(amara).andExpect(status().isOk()).andExpect(jsonPath("$.orderedByTasks").value(true)).andReturn()
                .getResponse().getContentAsString();
        List<String> ids = JsonPath.read(listing, "$.results[*].careerId");
        List<String> reasons = JsonPath.read(listing, "$.results[*].reason");

        assertThat(ids).isNotEqualTo(plain);
        // the ticked career is first: a Yes, ticked, then correlation
        assertThat(ids.get(0)).isEqualTo(ticked.get(0));
        TaskCards.Card yes = taskCards.ofUnitGroup(unitGroupOf(ticked.get(0)));
        assertThat(reasons.get(0)).startsWith("Why it is listed: You said you would enjoy " + yes.text().substring(0, 1).toLowerCase()
                + yes.text().substring(1) + ", a task KeSCO-2022 lists for this career's occupational group. You chose it from the "
                + "careers KeSCO-2022 lists for that work. Your strongest interests are ");
        // no score, percentage or fit label travels with it
        assertThat(listing).doesNotContain("correlation").doesNotContain("similarity").doesNotContain("%");
        assertThat(JsonPath.<Map<String, Object>>read(listing, "$").keySet()).containsExactlyInAnyOrder("takenAt", "orderedByTasks", "results");
        assertThat(JsonPath.<Map<String, Object>>read(listing, "$.results[0]").keySet()).containsExactlyInAnyOrder("rank", "careerId",
                "title", "industry", "description", "requiredSkills", "entryRoutes", "routeNotes", "reason");
        // and the list is the same on every visit: it is built again from what was stored
        assertThat(ids(linked(amara))).isEqualTo(ids);
    }

    @Test
    void theProfilePanelReadsBackTheTasksAnsweredYesAndNoAndNotSureIsNotShown() throws Exception {
        List<String> groups = taskCards.unitGroups().stream().sorted().limit(3).toList();
        List<Map<String, Object>> cards = List.of(card(taskCards.ofUnitGroup(groups.get(0)).cardId(), 1),
                card(taskCards.ofUnitGroup(groups.get(1)).cardId(), -1), card(taskCards.ofUnitGroup(groups.get(2)).cardId(), 0));

        save(amara, body(ict(), cards, List.of(), null, null)).andExpect(status().isOk()).andExpect(jsonPath("$.result.tasks.yes[0].text")
                .value(taskCards.ofUnitGroup(groups.get(0)).text()));

        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks.yes.length()").value(1))
                .andExpect(jsonPath("$.tasks.yes[0].text").value(taskCards.ofUnitGroup(groups.get(0)).text()))
                .andExpect(jsonPath("$.tasks.no.length()").value(1))
                .andExpect(jsonPath("$.tasks.no[0].text").value(taskCards.ofUnitGroup(groups.get(1)).text()));
        // all three are stored, the Not sure with the rest
        assertThat(count("interest_cards")).isEqualTo(3);
    }

    @Test
    void takingTheCheckAgainReplacesTheCardsWithTheScoresInOneStep() throws Exception {
        String first = taskCards.ofUnitGroup(taskCards.unitGroups().stream().sorted().findFirst().orElseThrow()).cardId();
        save(amara, body(ict(), List.of(card(first, 1)), List.of(), null, null)).andExpect(status().isOk());
        assertThat(count("interest_cards")).isEqualTo(1);

        save(amara, body(helper(), List.of(), List.of(), null, null)).andExpect(status().isOk());

        assertThat(count("interest_cards")).isZero();
        assertThat(count("interest_results")).isEqualTo(1);
        linked(amara).andExpect(jsonPath("$.orderedByTasks").value(false));
    }

    @Test
    void aNoMovesCareersDownAndNeverRemovesThem() throws Exception {
        // every task card the server asks is answered No; the list still holds as many careers as before
        List<Map<String, Object>> cards = new ArrayList<>();
        for (int guard = 0; guard < 20; guard++) {
            String next = cards(amara, body(ict(), cards, List.of(), false, null)).andReturn().getResponse().getContentAsString();
            if (!"task".equals(JsonPath.read(next, "$.next"))) {
                break;
            }
            cards.add(card(JsonPath.read(next, "$.card.id"), -1));
        }
        save(bola, body(ict(), List.of(), List.of(), null, null)).andExpect(status().isOk());
        List<String> plain = ids(linked(bola));

        save(amara, body(ict(), cards, List.of(), null, null)).andExpect(status().isOk());
        List<String> noes = ids(linked(amara));

        assertThat(cards).hasSize(8);
        assertThat(noes).hasSameSizeAs(plain).isNotEmpty();
    }

    // ===== refusals: nothing changes ===========================================================================

    @Test
    void aCardOrATickTheCheckDoesNotOfferIsRefusedAndTheEarlierResultAndItsCardsStay() throws Exception {
        String first = taskCards.ofUnitGroup(taskCards.unitGroups().stream().sorted().findFirst().orElseThrow()).cardId();
        save(amara, body(ict(), List.of(card(first, 1)), List.of(), null, null)).andExpect(status().isOk());
        List<String> groups = taskCards.unitGroups().stream().sorted().toList();
        List<Map<String, Object>> nine = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            nine.add(card(taskCards.ofUnitGroup(groups.get(i)).cardId(), 0));
        }
        String careerOfAnotherGroup = jdbc.queryForObject("SELECT career_id FROM career_records WHERE status = 'active' "
                + "AND substr(kesco_code, 1, 4) <> ? ORDER BY career_id LIMIT 1", String.class, groups.get(0));
        String someUnitGroup = jdbc.queryForObject("SELECT substr(kesco_code, 1, 4) FROM career_records WHERE career_id = ?", String.class,
                careerOfAnotherGroup);

        // an unknown card; a card twice; nine cards; an answer outside -1 to 1; a missing answer
        save(amara, body(ict(), List.of(card("TC0000", 1)), List.of(), null, null)).andExpect(status().isBadRequest());
        save(amara, body(ict(), List.of(card(first, 1), card(first, 0)), List.of(), null, null)).andExpect(status().isBadRequest());
        save(amara, body(ict(), nine, List.of(), null, null)).andExpect(status().isBadRequest());
        save(amara, body(ict(), List.of(card(first, 2)), List.of(), null, null)).andExpect(status().isBadRequest());
        save(amara, body(ict(), List.of(card(first, -2)), List.of(), null, null)).andExpect(status().isBadRequest());
        // a tick of a career that is not in that card's unit group; of a career that does not exist; the same career twice
        save(amara, body(ict(), List.of(), List.of(title(groups.get(0), careerOfAnotherGroup)), null, null)).andExpect(status().isBadRequest());
        save(amara, body(ict(), List.of(), List.of(title(someUnitGroup, "C999")), null, null)).andExpect(status().isBadRequest());
        save(amara, body(ict(), List.of(), List.of(title(someUnitGroup, careerOfAnotherGroup, careerOfAnotherGroup)), null, null))
                .andExpect(status().isBadRequest());
        // three title cards
        save(amara, body(ict(), List.of(), List.of(title(groups.get(0)), title(groups.get(1)), title(groups.get(2))), null, null))
                .andExpect(status().isBadRequest());
        // the same title card twice
        save(amara, body(ict(), List.of(), List.of(title(groups.get(0)), title(groups.get(0))), null, null)).andExpect(status().isBadRequest());

        // the earlier result and its one card are as they were
        assertThat(count("interest_cards")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT ref FROM interest_cards", String.class)).isEqualTo(first);
        // and the same refusals apply while choosing the next card
        cards(amara, body(ict(), List.of(card("TC0000", 1)), List.of(), null, null)).andExpect(status().isBadRequest());
        cards(amara, body(ict(), nine, List.of(), null, null)).andExpect(status().isBadRequest());
        cards(amara, body(ict(), List.of(), List.of(title(groups.get(0), careerOfAnotherGroup)), null, null))
                .andExpect(status().isBadRequest());
        cards(amara, body(ict().subList(0, 29), List.of(), List.of(), null, null)).andExpect(status().isBadRequest());
    }

    // ===== privacy (NFR-05, DR-08, FR-10) ======================================================================

    @Test
    void aStudentsCardsAreReadByNobodyElse() throws Exception {
        Walk walked = walk(amara, ict(), 0);
        save(amara, body(ict(), walked.cards(), walked.titles(), null, null)).andExpect(status().isOk());

        // Bola has taken the check without cards: she sees no tasks, and her list is not ordered by Amara's
        save(bola, body(ict(), List.of(), List.of(), null, null)).andExpect(status().isOk());
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(jsonPath("$.tasks.yes.length()").value(0));
        linked(bola).andExpect(jsonPath("$.orderedByTasks").value(false));
        // deleting Bola's result leaves Amara's cards
        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNoContent());
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.tasks.yes.length()").value(walked.cards().size()));
        // a student who has not taken the check reads nothing of Amara's
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNoContent());
    }

    @Test
    void anAnonymousCallerAndAnAdministratorAreRefusedEveryCall() throws Exception {
        String admin = adminToken();
        String first = taskCards.ofUnitGroup(taskCards.unitGroups().stream().sorted().findFirst().orElseThrow()).cardId();
        String payload = body(ict(), List.of(card(first, 1)), List.of(), null, null);

        mvc.perform(post("/api/interests/cards").contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/interests/cards").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content(payload)).andExpect(status().isForbidden());
        mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content(payload)).andExpect(status().isForbidden());
        assertThat(count("interest_results")).isZero();
        assertThat(count("interest_cards")).isZero();
    }

    @Test
    void deletingTheResultDeletesTheCardsAndSoDoesDeletingTheAccount() throws Exception {
        String first = taskCards.ofUnitGroup(taskCards.unitGroups().stream().sorted().findFirst().orElseThrow()).cardId();
        save(amara, body(ict(), List.of(card(first, 1)), List.of(), null, null)).andExpect(status().isOk());
        save(bola, body(helper(), List.of(card(first, -1)), List.of(), null, null)).andExpect(status().isOk());
        assertThat(count("interest_cards")).isEqualTo(2);

        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        assertThat(count("interest_cards")).isEqualTo(1);

        // FR-10: deleting the account removes the cards with nothing else done
        jdbc.update("DELETE FROM users WHERE email = 'bola@strathmore.edu'");
        assertThat(count("interest_cards")).isZero();
    }

    @Test
    void noCardReachesWhatTheLanguageModelIsGiven() throws Exception {
        Walk walked = walk(amara, ict(), 0);
        save(amara, body(ict(), walked.cards(), walked.titles(), null, null)).andExpect(status().isOk());
        long amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);

        // the block that goes into every prompt for this student holds none of their cards or ticks
        String block = String.valueOf(context.blockFor(amaraId));
        for (String text : walked.texts()) {
            assertThat(block).doesNotContain(text);
        }
        for (String career : walked.titleCareers()) {
            assertThat(block).doesNotContain(career);
        }
    }

    /** The assistant, conversation and memory code never refers to the cards: only the interest and recommendation code does. */
    @Test
    void noClassThatBuildsAPromptRefersToTheCardsOrTheirTable() throws IOException {
        Path root = Path.of("src/main/java/com/careerguidance/backend");
        try (Stream<Path> files = Files.walk(root)) {
            List<Path> offenders = files.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.toString().replace('\\', '/').contains("/backend/interest/"))
                    .filter(path -> !path.toString().replace('\\', '/').contains("/backend/recommendation/"))
                    .filter(path -> !path.toString().replace('\\', '/').contains("/backend/account/"))
                    .filter(path -> {
                        try {
                            String source = Files.readString(path);
                            return source.contains("TaskCards") || source.contains("InterestCards") || source.contains("CardAnswers")
                                    || source.contains("interest_cards") || source.contains("interest_pilot");
                        } catch (IOException e) {
                            throw new IllegalStateException(e);
                        }
                    }).toList();
            assertThat(offenders).as("classes outside interest, recommendation and the administrator's purge that mention the cards").isEmpty();
        }
    }

    // ===== helpers ===========================================================================================

    private ResultActions cards(String token, String body) throws Exception {
        return mvc.perform(post("/api/interests/cards").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions save(String token, String body) throws Exception {
        return mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions linked(String token) throws Exception {
        return mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private List<String> ids(ResultActions listing) throws Exception {
        return JsonPath.read(listing.andReturn().getResponse().getContentAsString(), "$.results[*].careerId");
    }

    private String unitGroupOf(String careerId) {
        return jdbc.queryForObject("SELECT substr(kesco_code, 1, 4) FROM career_records WHERE career_id = ?", String.class, careerId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    /** Every row of every table this part could write to. */
    private long rows() {
        return count("interest_results") + count("interest_cards") + count("interest_pilot_responses") + count("recommendations");
    }

    private String adminToken() throws Exception {
        return token("admin@test.local", "test-admin-password");
    }

    private String studentToken(String email) throws Exception {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        return token(email, "student-password");
    }

    private String token(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
