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
import com.careerguidance.backend.interest.CheckEngine.Careers;
import com.careerguidance.backend.interest.CheckEngine.Line;
import com.careerguidance.backend.interest.CheckEngine.Next;
import com.careerguidance.backend.interest.CheckEngine.Read;
import com.careerguidance.backend.interest.CheckEngine.Start;
import com.careerguidance.backend.interest.CheckEngine.StrandLine;
import com.careerguidance.backend.interest.CheckEngine.Type;
import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.picture.FieldStrands;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.picture.WorkKinds;

import tools.jackson.databind.json.JsonMapper;

/**
 * The adaptive check's rules (Decision 102, R-5; item 6C.7; Decision 146) on the real question banks, the real career pictures and the
 * real strands, with no model and no database: the same answers give the same questions; two students who start from different pictures
 * are asked different questions; answers can bring careers from outside the lead to the front; the second layer runs over the lead's
 * field's strands and reorders within it, and is skipped when the lead spans too many fields; the one outside question comes once, late
 * and framed; the say-back signs a line only from enough evidence, and a "Not sure" or a choice not taken is no evidence; the six kinds of
 * interest summarise what the answers leaned towards.
 */
class CheckEngineTest {

    private static final Path DATASETS = Path.of("../datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final WorkKinds KINDS = WorkKinds.load(DATASETS, JSON);
    private static final QuestionBank BANK = QuestionBank.load(DATASETS, JSON, KINDS);
    private static final FieldStrands STRANDS = FieldStrands.load(DATASETS, JSON);
    private static final StrandBank STRAND_BANK = StrandBank.load(DATASETS, JSON, STRANDS);
    private static final CheckEngine ENGINE = new CheckEngine(KINDS, BANK, STRANDS, STRAND_BANK,
            new InterestProperties(null).check().engine());

    private static final Map<String, double[]> PICTURES = new LinkedHashMap<>();
    private static final Map<String, String> GROUPS = new HashMap<>();
    private static final Map<String, String> FIELDS = new HashMap<>();

    static {
        try {
            for (Map<String, String> row : Csv.read(Files.readString(DATASETS.resolve("career-pictures.csv")))) {
                PICTURES.put(row.get("career_id"), KINDS.parse(KINDS.stored(row)));
            }
            for (Map<String, String> row : Csv.read(Files.readString(DATASETS.resolve("careers.csv")))) {
                GROUPS.put(row.get("career_id"), row.get("kesco_code").substring(0, 1));
                FIELDS.put(row.get("career_id"), STRANDS.fieldOfCode(row.get("kesco_code")));
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final Careers CAREERS = new Careers(PICTURES, GROUPS, FIELDS);
    private static final Start NOTHING = new Start(PictureScorer.Weights.of(new double[KINDS.size()]));

    /** A picture that wants these kinds strongly. */
    private static Start wants(String... kinds) {
        double[] w = new double[KINDS.size()];
        for (String k : kinds) {
            w[KINDS.indexOf(k)] = 1;
        }
        return new Start(PictureScorer.Weights.of(w));
    }

    private static Answered opener(int choice) {
        return new Answered(Type.OPENER, BANK.opener().id(), null, choice,
                BANK.opener().choices().stream().map(QuestionBank.Choice::kinds).toList(), List.of(), List.of());
    }

    private static Answered activity(String id, String answer) {
        return new Answered(Type.ACTIVITY, id, answer, null, List.of(), BANK.activity(id).orElseThrow().kinds(), List.of());
    }

    private static Answered strand(String id, String answer) {
        return Answered.strand(id, answer, STRAND_BANK.question(id).orElseThrow().strands(), List.of());
    }

    private static Careers careers(Map<String, String> fields) {
        return new Careers(PICTURES, GROUPS, fields);
    }

    /** Every step of a check answered as a student who enjoys what a career has most of and avoids what it has least, with its frames. */
    private record Walk(List<Answered> answers, List<Next> steps) {
    }

    private static Walk runAs(Start start, String career, Careers careers) {
        List<Answered> answers = new ArrayList<>();
        List<Next> steps = new ArrayList<>();
        double[] picture = PICTURES.get(career);
        for (int guard = 0; guard < 40; guard++) {
            Next next = ENGINE.next(start, answers, careers, Set.of(), false);
            steps.add(next);
            switch (next.what()) {
                case STOP -> {
                    return new Walk(answers, steps);
                }
                case OPENER -> {
                    int best = 0;
                    for (int i = 1; i < 4; i++) {
                        if (ENGINE.closeness(BANK.opener().choices().get(i).kinds(), picture)
                                > ENGINE.closeness(BANK.opener().choices().get(best).kinds(), picture)) {
                            best = i;
                        }
                    }
                    answers.add(opener(best));
                }
                case ASK -> {
                    double c = ENGINE.closeness(next.activity().kinds(), picture);
                    answers.add(new Answered(Type.ACTIVITY, next.activity().id(), c >= 0.62 ? "enjoy" : c <= 0.38 ? "avoid" : "unsure",
                            null, List.of(), next.activity().kinds(), List.of(), List.of(), next.outside()));
                }
                case ASK_STRAND -> {
                    double c = ENGINE.strandCloseness(next.strand().strands(), career);
                    answers.add(strand(next.strand().id(), c >= 0.5 ? "enjoy" : "avoid"));
                }
                default -> throw new AssertionError(next.what());
            }
        }
        throw new AssertionError("the check never stopped");
    }

    private static List<Answered> runAs(Start start, String career) {
        return runAs(start, career, CAREERS).answers();
    }

    private static List<String> ids(List<Answered> answers) {
        return answers.stream().map(Answered::id).toList();
    }

    @Test
    void theOpenerComesFirstAndTheSameAnswersAlwaysGiveTheSameNextQuestion() {
        assertThat(ENGINE.next(NOTHING, List.of(), CAREERS, Set.of(), true).what()).isEqualTo(Next.What.OPENER);

        List<Answered> answers = List.of(opener(1), activity("A060", "enjoy"), activity("A005", "avoid"));
        Next first = ENGINE.next(NOTHING, answers, CAREERS, Set.of(), true);
        for (int i = 0; i < 5; i++) {
            // the careers in another order make no difference either
            Map<String, double[]> shuffled = new LinkedHashMap<>();
            List<String> keys = new ArrayList<>(PICTURES.keySet());
            java.util.Collections.shuffle(keys, new java.util.Random(i));
            keys.forEach(k -> shuffled.put(k, PICTURES.get(k)));
            assertThat(ENGINE.next(NOTHING, answers, new Careers(shuffled, GROUPS, FIELDS), Set.of(), true).activity().id())
                    .isEqualTo(first.activity().id());
        }
        // and a whole check answered the same way twice asks the same questions in the same order
        assertThat(ids(runAs(NOTHING, "C001"))).isEqualTo(ids(runAs(NOTHING, "C001")));
    }

    @Test
    void twoStudentsWhoStartFromDifferentPicturesAreAskedDifferentQuestions() {
        List<Answered> same = List.of(opener(2));
        Next forCoding = ENGINE.next(wants("computers", "engineering"), same, CAREERS, Set.of(), false);
        Next forCaring = ENGINE.next(wants("caring", "supporting", "community"), same, CAREERS, Set.of(), false);

        assertThat(forCoding.what()).isEqualTo(Next.What.ASK);
        assertThat(forCaring.activity().id()).isNotEqualTo(forCoding.activity().id());
    }

    @Test
    void noQuestionIsAskedTwiceAndTheCheckStopsWithinItsLimits() {
        for (String career : List.of("C001", "C050", "C120", "C200", "C234")) {
            List<Answered> answers = runAs(NOTHING, career);
            assertThat(new LinkedHashSet<>(ids(answers))).hasSameSizeAs(answers);
            assertThat(answers.size()).isBetween(ENGINE.settings().minQuestions(), ENGINE.settings().maxQuestions());
            // at most one question from outside the student's area, and the kinds' layer within its cap
            assertThat(answers.stream().filter(Answered::outside).count()).isLessThanOrEqualTo(1);
            assertThat(answers.stream().filter(a -> a.type() == Type.OPENER || (a.type() == Type.ACTIVITY && !a.outside())).count())
                    .isLessThanOrEqualTo(ENGINE.settings().maxKindQuestions());
        }
    }

    @Test
    void answersCanBringACareerFromOutsideTheLeadToTheFront() {
        Start coding = wants("computers", "engineering");
        List<String> lead = ENGINE.top(coding, List.of(), 0, CAREERS, Set.of());
        // a student whose profile says software, but who enjoys every activity about plants, animals and the land
        List<Answered> answers = new ArrayList<>();
        answers.add(opener(1));
        for (QuestionBank.Activity a : BANK.activities()) {
            if (a.kinds().get(0).equals("nature") || a.kinds().get(0).equals("outdoors")) {
                answers.add(activity(a.id(), "enjoy"));
            }
        }
        List<String> top = ENGINE.top(coding, answers, answers.size(), CAREERS, Set.of());
        assertThat(top).isNotEmpty().allSatisfy(c -> assertThat(lead).doesNotContain(c));
        // and the lines it says back are what was answered, not what the picture held
        assertThat(ENGINE.sayBack(answers)).extracting(Line::kind).contains("nature", "outdoors").doesNotContain("computers");
    }

    @Test
    void aSetAsideCareerIsNeverInTheLeadTheQuestionsAreChosenFor() {
        Start coding = wants("computers");
        String first = ENGINE.top(coding, List.of(), 0, CAREERS, Set.of()).get(0);
        assertThat(ENGINE.top(coding, List.of(), 0, CAREERS, Set.of(first))).doesNotContain(first);
        assertThat(ENGINE.candidates(coding, List.of(), CAREERS, Set.of(first)).lead()).doesNotContain(first);
    }

    // ---- the second layer (Decision 146) ------------------------------------------------------------------------------------------

    @Test
    void whenTheLeadSitsInOneFieldTheStrandLayerFollowsTheKindsThenOneFramedOutsideQuestion() {
        // a student of software whose answers keep pointing at software: the lead is computing throughout
        Walk walk = runAs(wants("computers", "data"), "C001", CAREERS);
        List<Answered> answers = walk.answers();
        List<Integer> strandAt = new ArrayList<>();
        List<Integer> kindAt = new ArrayList<>();
        List<Integer> outsideAt = new ArrayList<>();
        for (int i = 0; i < answers.size(); i++) {
            Answered a = answers.get(i);
            if (a.type() == Type.STRAND) {
                strandAt.add(i);
            } else if (a.outside()) {
                outsideAt.add(i);
            } else {
                kindAt.add(i);
            }
        }
        assertThat(strandAt).hasSizeBetween(ENGINE.settings().strandMin(), ENGINE.settings().strandMax());
        assertThat(outsideAt).hasSize(1);
        // every kinds question before every strand question, and the outside question after them all
        assertThat(kindAt.get(kindAt.size() - 1)).isLessThan(strandAt.get(0));
        assertThat(outsideAt.get(0)).isGreaterThan(strandAt.get(strandAt.size() - 1));
        // the strand questions are the computing bank's, the first framed by the field, the outside one framed as such
        assertThat(answers.stream().filter(a -> a.type() == Type.STRAND).map(Answered::id)).allMatch(id -> id.startsWith("S-computing-"));
        List<Next> strandSteps = walk.steps().stream().filter(s -> s.what() == Next.What.ASK_STRAND).toList();
        assertThat(strandSteps.get(0).frame()).contains("computing").contains("which part");
        assertThat(strandSteps.subList(1, strandSteps.size())).allSatisfy(s -> assertThat(s.frame()).isNull());
        Next outside = walk.steps().stream().filter(Next::outside).findFirst().orElseThrow();
        assertThat(outside.frame()).isEqualTo(CheckEngine.OUTSIDE_FRAME);
        // the outside question is one the lead is far from and the careers of other major groups are close to
        List<String> lead = ENGINE.candidates(wants("computers", "data"), List.of(), CAREERS, Set.of()).lead();
        double near = lead.stream().mapToDouble(c -> ENGINE.closeness(outside.activity().kinds(), PICTURES.get(c))).average().orElse(0);
        assertThat(near).isLessThan(0.5);
    }

    @Test
    void strandAnswersReorderTheLeadWithinItsFieldAndNoStrandQuestionIsAskedTwice() {
        Start coding = wants("computers", "data");
        List<String> before = ENGINE.rank(coding, List.of(), CAREERS, Set.of()).stream().map(PictureScorer.Scored::careerId).toList();
        // "I'd enjoy it" to every security question of the computing bank, "I'd rather not" to every software one
        List<Answered> answers = new ArrayList<>();
        for (StrandBank.Question q : STRAND_BANK.questions()) {
            if (q.strands().get(0).equals("computing.security")) {
                answers.add(strand(q.id(), "enjoy"));
            } else if (q.strands().get(0).equals("computing.software")) {
                answers.add(strand(q.id(), "avoid"));
            }
        }
        List<String> after = ENGINE.rank(coding, answers, CAREERS, Set.of()).stream().map(PictureScorer.Scored::careerId).toList();
        // a security career rises past a software one in the same field
        assertThat(after.indexOf("C064")).isLessThan(after.indexOf("C001"));
        assertThat(after.indexOf("C064") - after.indexOf("C001")).isLessThan(before.indexOf("C064") - before.indexOf("C001"));
        // careers outside computing (by code, and carrying none of its strands) keep their order among themselves: the strands never
        // lift or sink a field
        java.util.function.Predicate<String> outside = c -> !"computing".equals(FIELDS.get(c))
                && STRANDS.strandsOf(c).stream().noneMatch(t -> t.startsWith("computing."));
        List<String> othersBefore = before.stream().filter(outside).toList();
        List<String> othersAfter = after.stream().filter(outside).toList();
        assertThat(othersAfter).isEqualTo(othersBefore);
        // and a strand question answered is not asked again
        Set<String> asked = new LinkedHashSet<>(ids(answers));
        Next next = ENGINE.next(coding, answers, CAREERS, Set.of(), false);
        if (next.what() == Next.What.ASK_STRAND) {
            assertThat(asked).doesNotContain(next.strand().id());
        }
    }

    @Test
    void aLeadSpreadOverManyFieldsSkipsTheStrandLayerAndStillGetsTheOneOutsideQuestion() {
        // every career its own field: no two leading careers share one, so the lead sits in eight fields and no strand question fits
        Map<String, String> scattered = new HashMap<>();
        PICTURES.keySet().forEach(c -> scattered.put(c, "field-" + c));
        Walk walk = runAs(wants("computers", "data"), "C001", careers(scattered));
        assertThat(walk.answers()).noneMatch(a -> a.type() == Type.STRAND);
        assertThat(walk.answers().stream().filter(Answered::outside).count()).isEqualTo(1);
        assertThat(walk.steps().stream().filter(Next::outside).findFirst().orElseThrow().frame()).isEqualTo(CheckEngine.OUTSIDE_FRAME);
    }

    @Test
    void aStrandLineNeedsAFullAnswersWorthAndIsKeptInWordsThatNameItsField() {
        String security = STRAND_BANK.questions().stream().filter(q -> q.strands().get(0).equals("computing.security")).map(StrandBank.Question::id)
                .findFirst().orElseThrow();
        String second = STRAND_BANK.questions().stream().filter(q -> q.strands().get(0).equals("computing.security")).map(StrandBank.Question::id)
                .skip(1).findFirst().orElseThrow();
        List<StrandLine> one = ENGINE.strandLines(List.of(strand(security, "enjoy")));
        assertThat(one).filteredOn(l -> l.strand().equals("computing.security")).singleElement().satisfies(l -> {
            assertThat(l.direction()).isEqualTo(Direction.FOR);
            assertThat(l.strength()).isEqualTo(Strength.MILD);
            assertThat(l.from()).containsExactly(1);
        });
        assertThat(ENGINE.strandLines(List.of(strand(security, "enjoy"), strand(second, "enjoy"))))
                .filteredOn(l -> l.strand().equals("computing.security")).singleElement()
                .satisfies(l -> assertThat(l.strength()).isEqualTo(Strength.STRONG));
        assertThat(ENGINE.strandLines(List.of(strand(security, "avoid")))).filteredOn(l -> l.strand().equals("computing.security"))
                .singleElement().satisfies(l -> assertThat(l.direction()).isEqualTo(Direction.AGAINST));
        assertThat(ENGINE.strandLines(List.of(strand(security, "unsure")))).isEmpty();
        // a strand answer says nothing about the kinds, and a kinds answer nothing about the strands
        assertThat(ENGINE.sayBack(List.of(strand(security, "enjoy")))).isEmpty();
        assertThat(ENGINE.strandLines(List.of(activity("A060", "enjoy")))).isEmpty();
        assertThat(CheckEngine.strandLineText(STRANDS, "computing.security", Direction.FOR)).isEqualTo("Would enjoy: Security, within computing");
        assertThat(CheckEngine.strandLineText(STRANDS, "computing.ai-data", Direction.AGAINST))
                .isEqualTo("Would rather avoid: AI and data, within computing");
    }

    /** Two answers to the one-strand questions of a strand, in the given words (the bank holds two for most strands). */
    private static List<Answered> strandAnswers(String strandId, String answer, int count) {
        return STRAND_BANK.questions().stream().filter(q -> q.strands().equals(List.of(strandId))).limit(count)
                .map(q -> strand(q.id(), answer)).toList();
    }

    private static List<Answered> threeStrongForOneMildAgainst() {
        List<Answered> answers = new ArrayList<>();
        answers.addAll(strandAnswers("computing.software", "enjoy", 2));
        answers.addAll(strandAnswers("computing.ai-data", "enjoy", 2));
        answers.addAll(strandAnswers("computing.security", "enjoy", 2));
        answers.addAll(strandAnswers("computing.hardware-iot", "avoid", 1));
        return answers;
    }

    @Test
    void theStrongestRatherNotStrandTakesTheThirdPlaceWhenThreeStrongEnjoyLinesWouldPushItOut() {
        List<StrandLine> lines = ENGINE.strandLines(threeStrongForOneMildAgainst());

        assertThat(lines).hasSize(CheckEngine.STRAND_LINES);
        assertThat(lines).extracting(StrandLine::strand).contains("computing.hardware-iot");
        assertThat(lines).filteredOn(l -> l.direction() == Direction.AGAINST).singleElement()
                .satisfies(l -> assertThat(l.strand()).isEqualTo("computing.hardware-iot"));
        // the two strongest "enjoy" lines stay, in the order of their evidence; only the third gives way
        assertThat(lines.subList(0, 2)).extracting(StrandLine::direction).containsOnly(Direction.FOR);
        assertThat(lines.get(2).direction()).isEqualTo(Direction.AGAINST);
    }

    @Test
    void theStrongestOfSeveralRatherNotStrandsIsTheOneOffered() {
        List<Answered> answers = new ArrayList<>(threeStrongForOneMildAgainst());
        answers.addAll(strandAnswers("computing.systems-support", "avoid", 2));

        assertThat(ENGINE.strandLines(answers)).filteredOn(l -> l.direction() == Direction.AGAINST).singleElement()
                .satisfies(l -> {
                    assertThat(l.strand()).isEqualTo("computing.systems-support");
                    assertThat(l.strength()).isEqualTo(Strength.STRONG);
                });
    }

    @Test
    void aSayBackThatAlreadyHoldsARatherNotLineIsLeftAsItWasAndNoOneIsAddedWhenNoneQualifies() {
        // an AGAINST line already among the three: nothing is replaced
        List<Answered> mixed = new ArrayList<>();
        mixed.addAll(strandAnswers("computing.software", "enjoy", 2));
        mixed.addAll(strandAnswers("computing.ai-data", "avoid", 2));
        mixed.addAll(strandAnswers("computing.security", "enjoy", 2));
        mixed.addAll(strandAnswers("computing.hardware-iot", "enjoy", 1));
        assertThat(ENGINE.strandLines(mixed)).extracting(StrandLine::strand)
                .containsExactlyInAnyOrder("computing.software", "computing.ai-data", "computing.security");
        // none that qualifies: three enjoy lines stay three enjoy lines
        List<Answered> allFor = new ArrayList<>(threeStrongForOneMildAgainst());
        allFor.removeIf(a -> a.id().equals(strandAnswers("computing.hardware-iot", "avoid", 1).get(0).id()));
        assertThat(ENGINE.strandLines(allFor)).hasSize(3).extracting(StrandLine::direction).containsOnly(Direction.FOR);
    }

    @Test
    void aRatherNotStrandLineThatIsKeptReachesThePictureScorersStrandTermAndLowersTheCareersCarryingIt() {
        String avoided = "computing.hardware-iot";
        List<StrandLine> lines = ENGINE.strandLines(threeStrongForOneMildAgainst());
        StrandLine against = lines.stream().filter(l -> l.strand().equals(avoided)).findFirst().orElseThrow();

        // kept as the say-back offered it, the line becomes the same strand entry the picture is built from (StudentPicture)
        List<StudentPicture.Entry> without = new ArrayList<>();
        for (StrandLine l : lines) {
            if (l != against) {
                without.add(strandEntry(l));
            }
        }
        List<StudentPicture.Entry> with = new ArrayList<>(without);
        with.add(strandEntry(against));

        PictureScorer.StrandWeights kept = PictureScorer.strandWeights(with, STRANDS);
        assertThat(kept.of(avoided)).isNegative();
        Map<String, Double> before = PictureScorer.strandTerms(PictureScorer.strandWeights(without, STRANDS), STRANDS, FIELDS, PICTURES.keySet());
        Map<String, Double> after = PictureScorer.strandTerms(kept, STRANDS, FIELDS, PICTURES.keySet());
        List<String> carrying = PICTURES.keySet().stream().filter(c -> STRANDS.strandsOf(c).contains(avoided)).toList();
        assertThat(carrying).isNotEmpty();
        // a career carrying the avoided strand and none of the enjoyed ones sinks below where it stood
        List<String> sinking = carrying.stream().filter(c -> STRANDS.strandsOf(c).stream().noneMatch(t -> lines.stream()
                .anyMatch(l -> l.direction() == Direction.FOR && l.strand().equals(t)))).toList();
        assertThat(sinking).isNotEmpty();
        sinking.forEach(c -> assertThat(after.getOrDefault(c, 0.0)).isLessThan(before.getOrDefault(c, 0.0)));
    }

    private static StudentPicture.Entry strandEntry(StrandLine line) {
        return new StudentPicture.Entry(0, StudentPicture.Type.STRAND,
                line.strand(), line.direction(), line.strength(), null, "words", StudentPicture.Source.FACET,
                null, "1", null);
    }

    // ---- the say-back ----------------------------------------------------------------------------------------------------------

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

    // ---- Decision 151: the model's questions after the bank -------------------------------------------------------------------

    /** The bank's part of a check, answered as a student drawn to what this career has most of. */
    private static List<Answered> bankPart(String career) {
        return new ArrayList<>(runAs(NOTHING, career, CAREERS).answers());
    }

    /** A model activity this career's picture would enjoy: its two strongest kinds. */
    private static Answered modelEnjoyed(int n, String career) {
        double[] p = PICTURES.get(career);
        int a = 0;
        int b = 1;
        for (int k = 0; k < p.length; k++) {
            if (p[k] > p[a]) {
                b = a;
                a = k;
            } else if (k != a && p[k] > p[b]) {
                b = k;
            }
        }
        return Answered.modelActivity("M" + n, "enjoy", List.of(KINDS.kinds().get(a).id(), KINDS.kinds().get(b).id()), List.of(),
                List.of());
    }

    @Test
    void afterTheBankTheModelWritesTenToSixteenQuestionsAndTheBankLayersStayClosed() {
        String career = PICTURES.keySet().iterator().next();
        List<Answered> answers = bankPart(career);
        int bank = answers.size();
        // with the model allowed, the next question after the bank is the model's, about the careers still close
        Next first = ENGINE.next(NOTHING, answers, CAREERS, Set.of(), true);
        assertThat(first.what()).isEqualTo(Next.What.MODEL);
        assertThat(first.lead()).hasSizeBetween(2, ENGINE.settings().lead());
        // without it, the check ends where the model's questions would begin, as before
        assertThat(ENGINE.next(NOTHING, answers, CAREERS, Set.of(), false).what()).isEqualTo(Next.What.STOP);

        for (int n = 1; n <= 16; n++) {
            Next next = ENGINE.next(NOTHING, answers, CAREERS, Set.of(), true);
            if (next.what() == Next.What.STOP) {
                break;
            }
            // once the model's part has begun, no bank layer opens again
            assertThat(next.what()).isEqualTo(Next.What.MODEL);
            answers.add(modelEnjoyed(n, career));
        }
        int late = answers.size() - bank;
        assertThat(late).isBetween(ENGINE.settings().modelMin(), ENGINE.settings().modelMax());
        assertThat(ENGINE.next(NOTHING, answers, CAREERS, Set.of(), true).what()).isEqualTo(Next.What.STOP);
    }

    @Test
    void aModelAnswerCountsAsEvidenceForItsKindsAndStrandsAndABankActivityCanStandInForIt() {
        Answered enjoyed = Answered.modelActivity("M1", "enjoy", List.of("nature", "science"), List.of("computing.software"), List.of());
        assertThat(CheckEngine.evidence(enjoyed)).extracting(CheckEngine.Evidence::kind).containsExactly("nature", "science");
        Answered chose = Answered.modelChoice("M2", 1, List.of(List.of("data"), List.of("caring")), List.of(List.of(), List.of()),
                List.of());
        assertThat(CheckEngine.evidence(chose)).singleElement().satisfies(e -> assertThat(e.kind()).isEqualTo("caring"));
        Answered unsure = Answered.modelChoice("M3", null, List.of(List.of("data"), List.of("caring")), List.of(), List.of());
        assertThat(CheckEngine.evidence(unsure)).isEmpty();
        assertThat(ENGINE.sayBack(List.of(enjoyed))).extracting(Line::kind).contains("nature");

        // the bank's next activity by the spread rule stands in when the model cannot write one, never one already asked
        String career = PICTURES.keySet().iterator().next();
        List<Answered> answers = bankPart(career);
        Next stand = ENGINE.fallback(NOTHING, answers, CAREERS, Set.of());
        assertThat(stand.what()).isEqualTo(Next.What.ASK);
        assertThat(answers).extracting(Answered::id).doesNotContain(stand.activity().id());
        answers.add(Answered.fallback(stand.activity().id(), "enjoy", stand.activity().kinds(), List.of()));
        assertThat(answers.get(answers.size() - 1).late()).isTrue();
        // and the model is asked again for the next one; the bank's layers stay closed
        assertThat(ENGINE.next(NOTHING, answers, CAREERS, Set.of(), true).what()).isEqualTo(Next.What.MODEL);
    }

    @Test
    void aScenarioThatTheLeadingCareersWouldAllAnswerAlikeSeparatesNothing() {
        List<String> lead = ENGINE.top(wants("caring"), List.of(), 0, CAREERS, Set.of()).subList(0, 4);
        assertThat(ENGINE.choicesReached(List.of(List.of("caring"), List.of("caring", "supporting")), lead, PICTURES)).isLessThanOrEqualTo(2);
        assertThat(ENGINE.choicesReached(List.of(List.of("caring"), List.of("caring")), lead, PICTURES)).isEqualTo(1);
    }
}
