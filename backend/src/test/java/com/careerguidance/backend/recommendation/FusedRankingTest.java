package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.careerguidance.backend.interest.UnitGroupTasks;
import com.careerguidance.backend.memory.Memory;

import tools.jackson.databind.json.JsonMapper;

/**
 * The fused ranking's plain parts (Decision 94 options 1 to 8): the fusion, the rules from memory, the "something different" career,
 * the query, a career's text, the explanation check and the re-order's arrangement. No database, no network.
 */
class FusedRankingTest {

    private static final Path REAL = Path.of("..", "datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final RankingV2Rules RULES = RankingV2Rules.load(REAL, JSON);

    // ---- fusion ---------------------------------------------------------------------------------------------------------------------

    @Test
    void fusionAddsOneOverKPlusPlaceForEachSignalAndBreaksTiesByTheTextPlaceThenTheIdentifier() {
        List<FusedRanking.Fused> fused = FusedRanking.fuse(List.of("C1", "C2", "C3", "C4"), List.of("C3", "C1"), List.of(), 60);

        // C1: 1/61 + 1/62; C3: 1/63 + 1/61; C2: 1/62; C4: 1/64.
        assertThat(fused).extracting(FusedRanking.Fused::careerId).containsExactly("C1", "C3", "C2", "C4");
        assertThat(fused.get(0).score()).isEqualTo(1.0 / 61 + 1.0 / 62);
    }

    @Test
    void theSameSignalsAlwaysGiveTheSameOrderAndASignalNamesOnlyCareersTheTextHolds() {
        List<String> text = List.of("C5", "C4", "C3", "C2", "C1");
        List<FusedRanking.Fused> once = FusedRanking.fuse(text, List.of("C1", "C9"), List.of("C2", "C2"), 60);
        List<FusedRanking.Fused> again = FusedRanking.fuse(text, List.of("C1", "C9"), List.of("C2", "C2"), 60);

        assertThat(once).isEqualTo(again);
        assertThat(once).extracting(FusedRanking.Fused::careerId).doesNotContain("C9").hasSize(5);
    }

    @Test
    void equalScoresGoToTheBetterTextPlace() {
        // C2 is second by text and first by interest; C1 first by text and second by interest: equal sums.
        List<FusedRanking.Fused> fused = FusedRanking.fuse(List.of("C1", "C2"), List.of("C2", "C1"), List.of(), 60);
        assertThat(fused).extracting(FusedRanking.Fused::careerId).containsExactly("C1", "C2");
    }

    @Test
    void refusedCareersLeaveTheOrder() {
        List<FusedRanking.Fused> fused = FusedRanking.fuse(List.of("C1", "C2", "C3"), List.of(), List.of(), 60);
        assertThat(FusedRanking.without(fused, Set.of("C2"))).extracting(FusedRanking.Fused::careerId).containsExactly("C1", "C3");
    }

    // ---- ruled out by a kept decision --------------------------------------------------------------------------------------------

    private static final Map<String, String> TITLES = Map.of("C003", "Nurse", "C032", "Critical Care Nurse", "C018",
            "Medical Practitioner", "C063", "Computer Programmer", "C010", "Advocate");

    @Test
    void aTitleNamedAfterTheCueIsRuledOut() {
        assertThat(FusedRanking.ruledOut(List.of("I have decided not to work as a nurse on hospital wards"), TITLES, RULES.ruledOutCue()))
                .containsExactly("C003");
        assertThat(FusedRanking.ruledOut(List.of("I have decided against becoming a computer programmer"), TITLES,
                RULES.ruledOutCue())).containsExactly("C063");
        assertThat(FusedRanking.ruledOut(List.of("I ruled out nurses"), TITLES, RULES.ruledOutCue())).containsExactly("C003");
        // A title the dataset writes in the plural is found in the singular too.
        assertThat(FusedRanking.ruledOut(List.of("I have decided against becoming a physicist"), Map.of("C040", "Physicists"),
                RULES.ruledOutCue())).containsExactly("C040");
    }

    @Test
    void aLongerTitleCountsAsItselfOnly() {
        assertThat(FusedRanking.ruledOut(List.of("I will not be a critical care nurse"), TITLES, RULES.ruledOutCue()))
                .containsExactly("C032");
    }

    @Test
    void aTitleBeforeTheCueOrInAnotherClauseOrWithNoCueIsKept() {
        assertThat(FusedRanking.ruledOut(List.of("I want to be an advocate, not a nurse"), TITLES, RULES.ruledOutCue()))
                .containsExactly("C003");
        assertThat(FusedRanking.ruledOut(List.of("I have decided to become an advocate"), TITLES, RULES.ruledOutCue())).isEmpty();
        assertThat(FusedRanking.ruledOut(List.of("Not sure yet. Advocate sounds good"), TITLES, RULES.ruledOutCue())).isEmpty();
    }

    // ---- something different ----------------------------------------------------------------------------------------------------

    @Test
    void theDifferentCareerIsTheFirstByInterestFromAnotherSubMajorGroupThatWasNotRefused() {
        Map<String, String> group = Map.of("A1", "25", "A2", "25", "B1", "22", "B2", "22", "C1", "26");
        assertThat(FusedRanking.different(List.of("A2", "B1", "C1"), List.of("A1"), Set.of("B1"), group)).isEqualTo("C1");
        assertThat(FusedRanking.different(List.of("A2"), List.of("A1"), Set.of(), group)).isNull();
        assertThat(FusedRanking.different(List.of(), List.of("A1"), Set.of(), group)).isNull();
    }

    // ---- the query ----------------------------------------------------------------------------------------------------------------

    private static Memory item(Memory.Kind kind, String content, Memory.Status status) {
        return new Memory(1, kind, content, Memory.Source.STATED, null, null, status, status == Memory.Status.PENDING
                ? Memory.Proposal.ADD : null, null, Instant.EPOCH, Instant.EPOCH);
    }

    @Test
    void theQueryReadsKeptGoalsInterestsStrengthsStoriesAndFacetsAndNeverARuleOrAPendingItem() {
        List<Memory> kept = List.of(item(Memory.Kind.GOAL, "Run a vet clinic", Memory.Status.KEPT),
                item(Memory.Kind.GOAL, "Pending goal", Memory.Status.PENDING),
                item(Memory.Kind.GOAL, "Old goal", Memory.Status.RETIRED),
                item(Memory.Kind.CONSTRAINT, "No hospitals", Memory.Status.KEPT),
                item(Memory.Kind.CONCERN, "Worried about fees", Memory.Status.KEPT),
                item(Memory.Kind.DECISION, "Not a nurse", Memory.Status.KEPT),
                item(Memory.Kind.STORY, "Volunteered at a shelter", Memory.Status.KEPT));
        String text = StudentQuery.text(new StudentQuery.Confirmed("BSc Zoology", List.of("Ecology"), List.of("Science"),
                List.of("animals"), "I love the outdoors", kept, List.of("Wants hands-on work with animals")),
                RULES.queryKinds(), RULES.queryMaxChars());

        assertThat(text).isEqualTo("Work I would enjoy: Wants hands-on work with animals. My goals: Run a vet clinic. My interests: "
                + "animals. In my own words: I love the outdoors. My strengths: Science. My experience: Volunteered at a shelter. "
                + "Courses: Ecology. Programme: BSc Zoology.");
    }

    @Test
    void aLongQueryKeepsWhatTheStudentSaidAboutTheWorkFirst() {
        String text = StudentQuery.text(new StudentQuery.Confirmed("BSc " + "x".repeat(200), List.of(), List.of("Skill"), List.of(),
                null, List.of(), List.of("Wants to design bridges")), RULES.queryKinds(), 150);
        assertThat(text).startsWith("Work I would enjoy: Wants to design bridges.").doesNotContain("Programme").hasSizeLessThan(151);
    }

    @Test
    void aRuleFileThatLetsTheQueryReadAConstraintIsRefused(@TempDir Path dir) throws Exception {
        String rules = Files.readString(REAL.resolve("curation-rules.json"))
                .replace("\"query_kinds\": [\"GOAL\", \"INTEREST\", \"STRENGTH\", \"STORY\"]",
                        "\"query_kinds\": [\"GOAL\", \"CONSTRAINT\"]");
        Files.writeString(dir.resolve("curation-rules.json"), rules);
        assertThatThrownBy(() -> RankingV2Rules.load(dir, JSON)).hasMessageContaining("may not read CONSTRAINT");
    }

    // ---- a career's text ----------------------------------------------------------------------------------------------------------

    @Test
    void aCareersTextIsItsLabelledPartsInTheRuleFilesOrderWithTheRoutesFirstClause() {
        UnitGroupTasks groups = new UnitGroupTasks(List.of(new UnitGroupTasks.UnitGroup("2512", "SOFTWARE DEVELOPERS", "d",
                List.of("designing software", "testing software"), 1)), "1");
        CareerDocuments documents = new CareerDocuments(RULES.documentFields(), groups, Map.of("C001", "Spend Time Sitting"),
                Pattern.compile("(?<=\\.)\\s+(?=[A-Z])"));
        String text = documents.of(new CareerDocuments.Record("C001", "2512-12", "Software Engineer", "Builds software.",
                "Programming; Critical Thinking", "Computer Science", "A qualification in Computer Science; degrees are placed via "
                        + "KUCCPS. Cut-offs vary."));

        assertThat(text).isEqualTo("Software Engineer. Builds software. Tasks: designing software; testing software. Skills: "
                + "Programming; Critical Thinking. Fields of study: Computer Science. Work settings: Spend Time Sitting. Entry route: "
                + "A qualification in Computer Science.");
        assertThat(documents.of(new CareerDocuments.Record("C999", "9999-99", "Other", "Does things", "", "", "")))
                .isEqualTo("Other. Does things.");
    }

    // ---- the explanation check and the re-order ------------------------------------------------------------------------------------

    @Test
    void anExplanationWithANumberAScoreAFitLabelOrAPredictionIsRefused() {
        for (String bad : List.of("You are a 90% match.", "This is a good fit for you.", "You have a strong chance.",
                "You would likely be hired.", "It pays well.", "You need a grade B.", "Your score is high.", "Ranked first.",
                "See https://example.com")) {
            assertThat(CareerExplanations.refusal(bad, "Build a project.")).as(bad).isNotNull();
        }
        assertThat(CareerExplanations.refusal("You enjoy taking things apart, and this work is about repairing machines.",
                "You have not shown troubleshooting yet; a robotics club would build it.")).isNull();
        assertThat(CareerExplanations.parse("{\"why\": \"\", \"what_it_takes\": \"x\"}")).isNull();
        assertThat(CareerExplanations.parse("not json")).isNull();
    }

    @Test
    void theReorderCanOnlyRearrangeTheHeadNeverAddOrDrop() {
        List<FusedRanking.Fused> order = List.of(new FusedRanking.Fused("A", 3), new FusedRanking.Fused("B", 2),
                new FusedRanking.Fused("C", 1), new FusedRanking.Fused("D", 0.5));
        List<FusedRanking.Fused> arranged = ListReorder.ByModel.arrange(order, 3, List.of("C", "X", "C", "A"));

        assertThat(arranged).extracting(FusedRanking.Fused::careerId).containsExactly("C", "A", "B", "D");
        assertThat(ListReorder.off().reorder(1, order, 3, "q")).isSameAs(order);
    }

    // ---- facets against (Decision 102(a), R-1) ---------------------------------------------------------------------------------

    @Test
    void anAgainstFacetPushesItsNearestCareerDownAndNeverLiftsOneAboveACareerFartherFromIt() {
        List<String> text = List.of("C001", "C002", "C003", "C004", "C005", "C006");
        List<FusedRanking.Fused> fused = FusedRanking.fuse(text, List.of("C002", "C001", "C004", "C003", "C006", "C005"), List.of(), 60);
        List<String> avoid = List.of("C001", "C003", "C005", "C002", "C004", "C006");

        List<String> before = fused.stream().map(FusedRanking.Fused::careerId).toList();
        List<String> after = FusedRanking.demoted(fused, List.of(new InterestRanking.AgainstOrder(avoid, 1.0)), text, 60).stream()
                .map(FusedRanking.Fused::careerId).toList();

        assertThat(after).containsExactlyInAnyOrderElementsOf(before);
        assertThat(after.indexOf("C001")).isGreaterThan(before.indexOf("C001"));
        for (String closer : avoid) {
            for (String farther : avoid.subList(avoid.indexOf(closer) + 1, avoid.size())) {
                if (before.indexOf(closer) > before.indexOf(farther)) {
                    assertThat(after.indexOf(closer)).as("%s above %s", closer, farther).isGreaterThan(after.indexOf(farther));
                }
            }
        }
        // no facet against: the order as it was
        assertThat(FusedRanking.demoted(fused, List.of(), text, 60)).isEqualTo(fused);
    }

    @Test
    void aFacetsCopyInMemoryIsNotReadIntoTheQueryAgain() {
        // Decision 102(a): the facet counts once, with its direction; an "avoid" facet's copy would otherwise lift what it avoids
        Memory copy = new Memory(2, Memory.Kind.INTEREST, "Would rather avoid record-keeping", Memory.Source.INFERRED,
                com.careerguidance.backend.memory.MemoryStore.INTEREST_CHECK, null, Memory.Status.KEPT, null, null, Instant.EPOCH,
                Instant.EPOCH);
        Memory own = new Memory(3, Memory.Kind.INTEREST, "Wildlife photography", Memory.Source.STATED, null, null, Memory.Status.KEPT,
                null, null, Instant.EPOCH, Instant.EPOCH);
        String text = StudentQuery.text(new StudentQuery.Confirmed(null, List.of(), List.of(), List.of(), null, List.of(copy, own),
                List.of()), RULES.queryKinds(), RULES.queryMaxChars());

        assertThat(text).isEqualTo("My interests: Wildlife photography.");
    }
}
