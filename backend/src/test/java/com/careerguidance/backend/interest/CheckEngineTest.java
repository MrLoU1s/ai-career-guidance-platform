package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.CheckEngine.Answered;
import com.careerguidance.backend.interest.CheckEngine.Line;
import com.careerguidance.backend.interest.CheckEngine.Next;
import com.careerguidance.backend.interest.CheckEngine.Read;
import com.careerguidance.backend.interest.CheckEngine.Type;
import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.picture.WorkKinds;

import tools.jackson.databind.json.JsonMapper;

/**
 * The adaptive check's rules (Decision 102, R-5; item 6C.7) on the real question bank and the real career pictures, with no model and
 * no database: the same answers give the same questions; two students who start from different pictures are asked different questions;
 * answers can bring careers from outside the lead to the front; the say-back signs a line only from enough evidence, and a "Not sure" or
 * a choice not taken is no evidence; the six kinds of interest summarise what the answers leaned towards.
 */
class CheckEngineTest {

    private static final Path DATASETS = Path.of("../datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final WorkKinds KINDS = WorkKinds.load(DATASETS, JSON);
    private static final QuestionBank BANK = QuestionBank.load(DATASETS, JSON, KINDS);
    private static final CheckEngine ENGINE = new CheckEngine(KINDS, BANK, new InterestProperties(null).check().engine());

    private static final Map<String, double[]> PICTURES = new LinkedHashMap<>();
    private static final Map<String, String> GROUPS = new HashMap<>();

    static {
        try {
            for (Map<String, String> row : Csv.read(Files.readString(DATASETS.resolve("career-pictures.csv")))) {
                PICTURES.put(row.get("career_id"), KINDS.parse(KINDS.stored(row)));
            }
            for (Map<String, String> row : Csv.read(Files.readString(DATASETS.resolve("careers.csv")))) {
                GROUPS.put(row.get("career_id"), row.get("kesco_code").substring(0, 1));
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final PictureScorer.Weights NOTHING = PictureScorer.Weights.of(new double[KINDS.size()]);

    /** A picture that wants these kinds strongly. */
    private static PictureScorer.Weights wants(String... kinds) {
        double[] w = new double[KINDS.size()];
        for (String k : kinds) {
            w[KINDS.indexOf(k)] = 1;
        }
        return PictureScorer.Weights.of(w);
    }

    private static Answered opener(int choice) {
        return new Answered(Type.OPENER, BANK.opener().id(), null, choice,
                BANK.opener().choices().stream().map(QuestionBank.Choice::kinds).toList(), List.of(), List.of());
    }

    private static Answered activity(String id, String answer) {
        return new Answered(Type.ACTIVITY, id, answer, null, List.of(), BANK.activity(id).orElseThrow().kinds(), List.of());
    }

    /** Answers the check to its end as a student who enjoys exactly the activities a career has most of, and avoids those it has least. */
    private static List<Answered> runAs(PictureScorer.Weights start, String career) {
        List<Answered> answers = new ArrayList<>();
        double[] picture = PICTURES.get(career);
        for (int guard = 0; guard < 30; guard++) {
            Next next = ENGINE.next(start, answers, PICTURES, GROUPS, Set.of(), false);
            if (next.what() == Next.What.STOP) {
                return answers;
            }
            if (next.what() == Next.What.OPENER) {
                int best = 0;
                for (int i = 1; i < 4; i++) {
                    if (ENGINE.closeness(BANK.opener().choices().get(i).kinds(), picture)
                            > ENGINE.closeness(BANK.opener().choices().get(best).kinds(), picture)) {
                        best = i;
                    }
                }
                answers.add(opener(best));
            } else {
                double c = ENGINE.closeness(next.activity().kinds(), picture);
                answers.add(activity(next.activity().id(), c >= 0.62 ? "enjoy" : c <= 0.38 ? "avoid" : "unsure"));
            }
        }
        throw new AssertionError("the check never stopped");
    }

    private static List<String> ids(List<Answered> answers) {
        return answers.stream().map(Answered::id).toList();
    }

    @Test
    void theOpenerComesFirstAndTheSameAnswersAlwaysGiveTheSameNextQuestion() {
        assertThat(ENGINE.next(NOTHING, List.of(), PICTURES, GROUPS, Set.of(), true).what()).isEqualTo(Next.What.OPENER);

        List<Answered> answers = List.of(opener(1), activity("A060", "enjoy"), activity("A005", "avoid"));
        Next first = ENGINE.next(NOTHING, answers, PICTURES, GROUPS, Set.of(), true);
        for (int i = 0; i < 5; i++) {
            // the careers in another order make no difference either
            Map<String, double[]> shuffled = new LinkedHashMap<>();
            List<String> keys = new ArrayList<>(PICTURES.keySet());
            java.util.Collections.shuffle(keys, new java.util.Random(i));
            keys.forEach(k -> shuffled.put(k, PICTURES.get(k)));
            assertThat(ENGINE.next(NOTHING, answers, shuffled, GROUPS, Set.of(), true).activity().id()).isEqualTo(first.activity().id());
        }
        // and a whole check answered the same way twice asks the same questions in the same order
        assertThat(ids(runAs(NOTHING, "C001"))).isEqualTo(ids(runAs(NOTHING, "C001")));
    }

    @Test
    void twoStudentsWhoStartFromDifferentPicturesAreAskedDifferentQuestions() {
        List<Answered> same = List.of(opener(2));
        Next forCoding = ENGINE.next(wants("computers", "engineering"), same, PICTURES, GROUPS, Set.of(), false);
        Next forCaring = ENGINE.next(wants("caring", "supporting", "community"), same, PICTURES, GROUPS, Set.of(), false);

        assertThat(forCoding.what()).isEqualTo(Next.What.ASK);
        assertThat(forCaring.activity().id()).isNotEqualTo(forCoding.activity().id());
    }

    @Test
    void noQuestionIsAskedTwiceAndTheCheckStopsWithinItsLimits() {
        for (String career : List.of("C001", "C050", "C120", "C200", "C234")) {
            List<Answered> answers = runAs(NOTHING, career);
            assertThat(new LinkedHashSet<>(ids(answers))).hasSameSizeAs(answers);
            assertThat(answers.size()).isBetween(ENGINE.settings().minQuestions(), ENGINE.settings().maxQuestions());
        }
    }

    @Test
    void answersCanBringACareerFromOutsideTheLeadToTheFront() {
        PictureScorer.Weights coding = wants("computers", "engineering");
        List<String> lead = PictureScorer.rank(coding, PICTURES, Map.of(), Set.of()).stream().limit(8).map(PictureScorer.Scored::careerId)
                .toList();
        // a student whose profile says software, but who enjoys every activity about plants, animals and the land
        List<Answered> answers = new ArrayList<>();
        answers.add(opener(1));
        for (QuestionBank.Activity a : BANK.activities()) {
            if (a.kinds().get(0).equals("nature") || a.kinds().get(0).equals("outdoors")) {
                answers.add(activity(a.id(), "enjoy"));
            }
        }
        List<String> top = ENGINE.top(coding, answers, answers.size(), PICTURES, Set.of());
        assertThat(top).isNotEmpty().allSatisfy(c -> assertThat(lead).doesNotContain(c));
        // and the lines it says back are what was answered, not what the picture held
        assertThat(ENGINE.sayBack(answers)).extracting(Line::kind).contains("nature", "outdoors").doesNotContain("computers");
    }

    @Test
    void aSetAsideCareerIsNeverInTheLeadTheQuestionsAreChosenFor() {
        PictureScorer.Weights coding = wants("computers");
        String first = ENGINE.top(coding, List.of(), 0, PICTURES, Set.of()).get(0);
        assertThat(ENGINE.top(coding, List.of(), 0, PICTURES, Set.of(first))).doesNotContain(first);
        assertThat(ENGINE.candidates(coding, PICTURES, GROUPS, Set.of(first)).lead()).doesNotContain(first);
    }

    @Test
    void aLineNeedsAFullAnswersWorthOfEvidenceAndNotSureOrAChoiceNotTakenIsNone() {
        // one "I'd enjoy it" to an activity that mainly tests a kind: a mild line; a second makes it strong
        List<Line> one = ENGINE.sayBack(List.of(activity("A060", "enjoy")));
        assertThat(one).filteredOn(l -> l.kind().equals("nature")).singleElement().satisfies(l -> {
            assertThat(l.direction()).isEqualTo(Direction.FOR);
            assertThat(l.strength()).isEqualTo(Strength.MILD);
            assertThat(l.from()).containsExactly(1);
        });
        // a kind only named second is half an answer's worth: no line from one answer
        assertThat(one).extracting(Line::kind).doesNotContain("physical", "outdoors");
        List<Line> two = ENGINE.sayBack(List.of(activity("A060", "enjoy"), activity("A059", "enjoy")));
        assertThat(two).filteredOn(l -> l.kind().equals("nature")).singleElement()
                .satisfies(l -> assertThat(l.strength()).isEqualTo(Strength.STRONG));
        // "I'd rather not" signs against
        assertThat(ENGINE.sayBack(List.of(activity("A091", "avoid")))).filteredOn(l -> l.kind().equals("records")).singleElement()
                .satisfies(l -> assertThat(l.direction()).isEqualTo(Direction.AGAINST));
        // "Not sure", and a choice of the opener not taken, say nothing
        assertThat(ENGINE.sayBack(List.of(activity("A060", "unsure")))).isEmpty();
        assertThat(ENGINE.sayBack(List.of(opener(0)))).extracting(Line::kind).containsExactly("public")
                .doesNotContain("hands", "data", "creating");
        // words read by the model count: a strong statement is two answers' worth
        Answered words = new Answered(Type.ACTIVITY, "A060", null, null, List.of(), BANK.activity("A060").orElseThrow().kinds(),
                List.of(new Read("caring", Direction.AGAINST, Strength.STRONG)));
        assertThat(ENGINE.sayBack(List.of(words))).singleElement().satisfies(l -> {
            assertThat(l.kind()).isEqualTo("caring");
            assertThat(l.direction()).isEqualTo(Direction.AGAINST);
            assertThat(l.strength()).isEqualTo(Strength.STRONG);
        });
    }

    @Test
    void theSayBackOffersAtMostItsLimitTheMostEvidenceFirst() {
        List<Answered> answers = new ArrayList<>();
        for (QuestionBank.Activity a : BANK.activities().subList(0, 16)) {
            answers.add(activity(a.id(), "enjoy"));
        }
        List<Line> lines = ENGINE.sayBack(answers);
        assertThat(lines).hasSizeLessThanOrEqualTo(ENGINE.settings().maxLines());
        assertThat(lines).extracting(Line::kind).doesNotHaveDuplicates();
    }

    @Test
    void theSixKindsOfInterestSummariseWhatTheAnswersLeanedTowards() {
        List<Answered> analyst = List.of(opener(3), activity("A046", "enjoy"), activity("A053", "enjoy"));
        assertThat(ENGINE.leaning(analyst)).first().isEqualTo(InterestType.INVESTIGATIVE);
        assertThat(ENGINE.leaning(analyst)).hasSizeLessThanOrEqualTo(2);
        // a kind two types name counts for the one it is closest to: work for communities reads as helping, never as creating
        List<Answered> community = List.of(activity("A041", "enjoy"), activity("A035", "enjoy"));
        assertThat(ENGINE.leaning(community)).contains(InterestType.SOCIAL).doesNotContain(InterestType.ARTISTIC);
        // answers that lean nowhere give no summary
        assertThat(ENGINE.leaning(List.of(activity("A046", "unsure")))).isEmpty();
    }

    @Test
    void aLineIsKeptInWordsMadeByRuleSoAFlipChangesThemWithIt() {
        WorkKinds.Kind outdoors = KINDS.find("outdoors").orElseThrow();
        assertThat(CheckEngine.lineText(outdoors, Direction.FOR)).isEqualTo("Would enjoy: Working outdoors");
        assertThat(CheckEngine.lineText(outdoors, Direction.AGAINST)).isEqualTo("Would rather avoid: Working outdoors");
    }

    @Test
    void aScenarioThatTheLeadingCareersWouldAllAnswerAlikeSeparatesNothing() {
        List<String> lead = ENGINE.top(wants("caring"), List.of(), 0, PICTURES, Set.of()).subList(0, 4);
        assertThat(ENGINE.choicesReached(List.of(List.of("caring"), List.of("caring", "supporting")), lead, PICTURES)).isLessThanOrEqualTo(2);
        assertThat(ENGINE.choicesReached(List.of(List.of("caring"), List.of("caring")), lead, PICTURES)).isEqualTo(1);
    }
}
