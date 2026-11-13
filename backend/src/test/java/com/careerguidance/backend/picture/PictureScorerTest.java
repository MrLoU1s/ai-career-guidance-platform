package com.careerguidance.backend.picture;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.picture.PictureScorer.Scored;
import com.careerguidance.backend.picture.StudentPicture.Entry;
import com.careerguidance.backend.picture.StudentPicture.Source;
import com.careerguidance.backend.picture.StudentPicture.Type;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item 6B.8's rules that must always hold (Decision 102, R-9), on the scorer alone and on the real career pictures: an entry against a
 * kind of work never lifts a career; every active career can be reached by some picture; the same picture gives the same order; what
 * the student brings counts beside the work wanted (Decision 141); no tie is broken by an identifier (N-6); the reasons name only kinds the
 * student wants.
 */
class PictureScorerTest {

    private static final Path DATASETS = Path.of("../datasets");
    private static final WorkKinds KINDS = WorkKinds.load(DATASETS, JsonMapper.builder().build());

    /** The real career pictures, as the import stores them. */
    private static Map<String, double[]> realPictures() throws Exception {
        Map<String, double[]> pictures = new LinkedHashMap<>();
        for (Map<String, String> row : Csv.read(java.nio.file.Files.readString(DATASETS.resolve("career-pictures.csv")))) {
            pictures.put(row.get("career_id"), KINDS.parse(KINDS.stored(row)));
        }
        return pictures;
    }

    private static Entry work(String kind, Direction direction, Strength strength) {
        return new Entry(0, Type.WORK, kind, direction, strength, null, "words", Source.FACET, null, "1", null);
    }

    private static List<String> ids(List<Scored> order) {
        return order.stream().map(Scored::careerId).toList();
    }

    @Test
    void anEntryAgainstAKindNeverLiftsACareerWithMoreOfItAboveOneWithLessAndNeverRaisesAScore() throws Exception {
        Map<String, double[]> pictures = realPictures();
        Random random = new Random(102);
        List<String> kinds = KINDS.ids();
        for (int trial = 0; trial < 60; trial++) {
            List<Entry> before = new ArrayList<>();
            for (int i = 0; i < 1 + random.nextInt(4); i++) {
                before.add(work(kinds.get(random.nextInt(kinds.size())), random.nextInt(4) == 0 ? Direction.AGAINST : Direction.FOR,
                        random.nextBoolean() ? Strength.STRONG : Strength.MILD));
            }
            String avoided = kinds.get(random.nextInt(kinds.size()));
            List<Entry> after = new ArrayList<>(before);
            after.add(work(avoided, Direction.AGAINST, random.nextBoolean() ? Strength.STRONG : Strength.MILD));
            Map<String, Double> bring = new HashMap<>();
            if (random.nextBoolean()) {
                pictures.keySet().forEach(id -> bring.put(id, random.nextDouble()));
            }
            Map<String, Scored> was = new HashMap<>();
            PictureScorer.rank(PictureScorer.weights(before, KINDS), pictures, bring, Set.of()).forEach(s -> was.put(s.careerId(), s));
            List<Scored> now = PictureScorer.rank(PictureScorer.weights(after, KINDS), pictures, bring, Set.of());
            int k = KINDS.indexOf(avoided);
            for (Scored s : now) {
                assertThat(s.score()).isLessThanOrEqualTo(was.get(s.careerId()).score() + 1e-12);
            }
            // pairwise: a career with more of the avoided kind that was below one with less is still below it
            for (int i = 0; i < now.size(); i++) {
                for (int j = i + 1; j < now.size(); j++) {
                    Scored upper = now.get(i);
                    Scored lower = now.get(j);
                    if (pictures.get(upper.careerId())[k] > pictures.get(lower.careerId())[k]) {
                        assertThat(was.get(upper.careerId()).score()).isGreaterThanOrEqualTo(was.get(lower.careerId()).score() - 1e-12);
                    }
                }
            }
        }
    }

    @Test
    void everyActiveCareerIsInTheFirstFiveForSomePictureOfAFewEntries() throws Exception {
        Map<String, double[]> pictures = realPictures();
        int n = KINDS.size();
        double[] mean = new double[n];
        pictures.values().forEach(p -> {
            for (int i = 0; i < n; i++) {
                mean[i] += p[i] / pictures.size();
            }
        });
        List<String> unreachable = new ArrayList<>();
        for (Map.Entry<String, double[]> career : pictures.entrySet()) {
            double[] v = career.getValue();
            List<Integer> high = sortedBy(n, i -> -(v[i] - mean[i])).subList(0, 5);
            List<Integer> low = sortedBy(n, i -> v[i] - mean[i]).subList(0, 5);
            boolean reached = false;
            for (List<Integer> wanted : subsets(high)) {
                for (List<Integer> avoided : subsets(low)) {
                    if (wanted.isEmpty() || wanted.size() > 3 || avoided.size() > 3 || reached) {
                        continue;
                    }
                    double[] w = new double[n];
                    wanted.forEach(i -> w[i] = 1);
                    avoided.forEach(i -> w[i] = -1);
                    PictureScorer.Weights weights = PictureScorer.Weights.of(w);
                    double mine = PictureScorer.want(weights, v);
                    long above = pictures.values().stream().filter(p -> PictureScorer.want(weights, p) > mine).count();
                    reached = above < 5;
                }
            }
            if (!reached) {
                unreachable.add(career.getKey());
            }
        }
        assertThat(unreachable).isEmpty();
    }

    @Test
    void theSamePictureAlwaysGivesTheSameOrderAndNoTwoCareersTie() throws Exception {
        Map<String, double[]> pictures = realPictures();
        List<Entry> entries = List.of(work("caring", Direction.FOR, Strength.STRONG), work("desk", Direction.AGAINST, Strength.MILD));
        PictureScorer.Weights w = PictureScorer.weights(entries, KINDS);
        List<String> first = ids(PictureScorer.rank(w, pictures, Map.of(), Set.of()));
        // the same picture, the careers offered in another order: the same list
        Map<String, double[]> reversed = new LinkedHashMap<>();
        new ArrayList<>(pictures.keySet()).reversed().forEach(id -> reversed.put(id, pictures.get(id)));
        assertThat(ids(PictureScorer.rank(w, reversed, Map.of(), Set.of()))).isEqualTo(first);
        assertThat(first).hasSize(pictures.size()).doesNotHaveDuplicates();
    }

    @Test
    void aTieIsBrokenByThePicturesNeverByTheIdentifier() {
        // two careers equal on the one kind wanted: the one closer in shape comes first, whichever identifier is smaller
        double[] w = new double[KINDS.size()];
        w[KINDS.indexOf("caring")] = 1;
        double[] closer = new double[KINDS.size()];
        double[] farther = new double[KINDS.size()];
        closer[KINDS.indexOf("caring")] = 0.9;
        farther[KINDS.indexOf("caring")] = 0.9;
        farther[KINDS.indexOf("data")] = 0.8;
        Map<String, double[]> pictures = new LinkedHashMap<>();
        pictures.put("C001", farther);
        pictures.put("C999", closer);
        assertThat(ids(PictureScorer.rank(PictureScorer.Weights.of(w), pictures, Map.of(), Set.of()))).containsExactly("C999", "C001");
    }

    @Test
    void whatTheStudentBringsCountsBesideTheWorkWantedAndAloneWhenNothingIsWanted() {
        double[] w = new double[KINDS.size()];
        int caring = KINDS.indexOf("caring");
        w[caring] = 1;
        double[] far = new double[KINDS.size()];
        double[] near = new double[KINDS.size()];
        double[] distant = new double[KINDS.size()];
        far[caring] = 0.95;
        near[caring] = 0.80;
        distant[caring] = 0.40;
        Map<String, double[]> pictures = new LinkedHashMap<>(Map.of("FAR", far, "NEAR", near, "DISTANT", distant));
        // everything the student brings points at NEAR and DISTANT, nothing at FAR
        Map<String, Double> bring = Map.of("FAR", 0.0, "NEAR", 1.0, "DISTANT", 1.0);
        List<String> order = ids(PictureScorer.rank(PictureScorer.Weights.of(w), pictures, bring, Set.of()));
        // Decision 141: NEAR (0.15 behind on the work wanted, but everything the student brings) passes FAR; DISTANT, 0.55 behind,
        // does not: what the student brings weighs 0.35 of the score, the work wanted 0.65
        assertThat(order).containsExactly("NEAR", "FAR", "DISTANT");
        // with nothing wanted, the text match is the order
        assertThat(ids(PictureScorer.rank(PictureScorer.Weights.of(new double[KINDS.size()]), pictures, bring, Set.of())).subList(2, 3))
                .containsExactly("FAR");
    }

    @Test
    void theInterestsListSpeaksOncePerKindWhateverItsLength() {
        // seven interest entries about nature against one programme entry about computers (Decision 141)
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            entries.add(new Entry(0, Type.WORK, "nature", Direction.FOR, Strength.STRONG, null, "wildlife", Source.INTERESTS, null,
                    "interests-" + i, null));
        }
        entries.add(new Entry(0, Type.WORK, "computers", Direction.FOR, Strength.STRONG, null, "computer science", Source.PROGRAMME,
                null, "programme", null));
        PictureScorer.Weights w = PictureScorer.weights(entries, KINDS);
        assertThat(w.net()[KINDS.indexOf("nature")]).isEqualTo(1.0);
        assertThat(w.net()[KINDS.indexOf("computers")]).isEqualTo(Source.PROGRAMME.weight());
        assertThat(w.wanted()).isEqualTo(1.0 + Source.PROGRAMME.weight());
    }

    @Test
    void setAsideCareersAreNotScoredAndReasonsNameOnlyWantedKinds() {
        double[] w = new double[KINDS.size()];
        w[KINDS.indexOf("caring")] = 1;
        w[KINDS.indexOf("desk")] = -1;
        double[] career = new double[KINDS.size()];
        career[KINDS.indexOf("caring")] = 0.9;
        career[KINDS.indexOf("desk")] = 0.95;
        career[KINDS.indexOf("data")] = 0.99;
        assertThat(PictureScorer.matching(PictureScorer.Weights.of(w), career, KINDS, 3)).extracting(WorkKinds.Kind::id).containsExactly("caring");
        Map<String, double[]> pictures = Map.of("A", career, "B", career.clone());
        assertThat(ids(PictureScorer.rank(PictureScorer.Weights.of(w), pictures, Map.of(), Set.of("A")))).containsExactly("B");
    }

    // ---- the strands (Decision 146) ---------------------------------------------------------------------------------------------

    private static final FieldStrands STRANDS = FieldStrands.load(DATASETS, JsonMapper.builder().build());

    /** The field each real career's KeSCO code places it in. */
    private static Map<String, String> realFields() throws Exception {
        Map<String, String> fields = new HashMap<>();
        for (Map<String, String> row : Csv.read(java.nio.file.Files.readString(DATASETS.resolve("careers.csv")))) {
            fields.put(row.get("career_id"), STRANDS.fieldOfCode(row.get("kesco_code")));
        }
        return fields;
    }

    private static Entry strand(String strand, Direction direction, Strength strength) {
        return new Entry(0, Type.STRAND, strand, direction, strength, null, "words", Source.FACET, null, "1", null);
    }

    @Test
    void aStrandEntryReordersCareersWithinItsFieldAndLeavesEveryFieldStanding() throws Exception {
        Map<String, double[]> pictures = realPictures();
        Map<String, String> fields = realFields();
        PictureScorer.Weights wanted = PictureScorer.weights(List.of(work("computers", Direction.FOR, Strength.STRONG),
                work("data", Direction.FOR, Strength.STRONG)), KINDS);
        List<String> before = ids(PictureScorer.rank(wanted, pictures, Map.of(), Set.of()));
        PictureScorer.StrandWeights strands = PictureScorer.strandWeights(List.of(strand("computing.security", Direction.FOR, Strength.STRONG)),
                STRANDS);
        Map<String, Double> terms = PictureScorer.strandTerms(strands, STRANDS, fields, pictures.keySet());
        List<String> after = ids(PictureScorer.rank(wanted, pictures, Map.of(), Set.of(), terms));
        // a security career rises past a software one in the same field
        assertThat(after.indexOf("C064")).isLessThan(after.indexOf("C001"));
        assertThat(after.indexOf("C064") - after.indexOf("C001")).isLessThan(before.indexOf("C064") - before.indexOf("C001"));
        // the term is centred within the field: the field's members sum to nothing, and no career outside it has one
        double sum = 0;
        for (Map.Entry<String, Double> t : terms.entrySet()) {
            sum += t.getValue();
            boolean inComputing = "computing".equals(fields.get(t.getKey()))
                    || STRANDS.strandsOf(t.getKey()).stream().anyMatch(x -> x.startsWith("computing."));
            assertThat(inComputing).as(t.getKey() + " is in computing").isTrue();
        }
        assertThat(sum).isCloseTo(0, org.assertj.core.data.Offset.offset(1e-9));
        // so the careers outside computing keep their order among themselves
        List<String> othersBefore = before.stream().filter(c -> !terms.containsKey(c)).toList();
        List<String> othersAfter = after.stream().filter(c -> !terms.containsKey(c)).toList();
        assertThat(othersAfter).isEqualTo(othersBefore);
        // and the same entries give the same order whatever the careers' order
        Map<String, double[]> shuffled = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>(pictures.keySet());
        java.util.Collections.shuffle(keys, new Random(146));
        keys.forEach(k -> shuffled.put(k, pictures.get(k)));
        assertThat(ids(PictureScorer.rank(wanted, shuffled, Map.of(), Set.of(), terms))).isEqualTo(after);
    }

    @Test
    void aStrandAvoidedNeverLiftsACareerCarryingItAboveOneInItsFieldThatDoesNot() throws Exception {
        Map<String, double[]> pictures = realPictures();
        Map<String, String> fields = realFields();
        Random random = new Random(146);
        List<String> ids = STRANDS.strandIds();
        PictureScorer.Weights wanted = PictureScorer.weights(List.of(work("computers", Direction.FOR, Strength.MILD),
                work("caring", Direction.FOR, Strength.MILD), work("data", Direction.FOR, Strength.MILD)), KINDS);
        for (int trial = 0; trial < 40; trial++) {
            List<Entry> before = new ArrayList<>();
            for (int i = 0; i < random.nextInt(3); i++) {
                before.add(strand(ids.get(random.nextInt(ids.size())), random.nextBoolean() ? Direction.FOR : Direction.AGAINST,
                        random.nextBoolean() ? Strength.STRONG : Strength.MILD));
            }
            String avoided = ids.get(random.nextInt(ids.size()));
            List<Entry> after = new ArrayList<>(before);
            after.add(strand(avoided, Direction.AGAINST, random.nextBoolean() ? Strength.STRONG : Strength.MILD));
            List<String> was = ids(PictureScorer.rank(wanted, pictures, Map.of(), Set.of(),
                    PictureScorer.strandTerms(PictureScorer.strandWeights(before, STRANDS), STRANDS, fields, pictures.keySet())));
            List<String> now = ids(PictureScorer.rank(wanted, pictures, Map.of(), Set.of(),
                    PictureScorer.strandTerms(PictureScorer.strandWeights(after, STRANDS), STRANDS, fields, pictures.keySet())));
            String field = STRANDS.fieldOfStrand(avoided).orElseThrow().id();
            for (String a : pictures.keySet()) {
                if (!STRANDS.strandsOf(a).contains(avoided)) {
                    continue;
                }
                for (String b : pictures.keySet()) {
                    boolean sameField = field.equals(fields.get(b)) || STRANDS.strandsOf(b).stream().anyMatch(x -> x.startsWith(field + "."));
                    if (!sameField || STRANDS.strandsOf(b).contains(avoided)) {
                        continue;
                    }
                    if (was.indexOf(a) > was.indexOf(b)) {
                        assertThat(now.indexOf(a)).as(a + " stays below " + b + " when " + avoided + " is avoided").isGreaterThan(now.indexOf(b));
                    }
                }
            }
        }
    }

    @Test
    void theReasonsNameOnlyStrandsTheStudentWants() {
        PictureScorer.StrandWeights weights = PictureScorer.strandWeights(List.of(strand("computing.security", Direction.FOR, Strength.STRONG),
                strand("computing.networks-cloud", Direction.AGAINST, Strength.STRONG)), STRANDS);
        // C064, Information Security Analyst, carries security and networks-cloud
        assertThat(PictureScorer.matchingStrands(weights, "C064", STRANDS, 2)).extracting(FieldStrands.Strand::id).containsExactly("computing.security");
        assertThat(PictureScorer.matchingStrands(weights, "C001", STRANDS, 2)).isEmpty();
        assertThat(STRANDS.labelWithField("computing.security")).isEqualTo("Security, within computing");
    }

    private static List<Integer> sortedBy(int n, java.util.function.IntToDoubleFunction key) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            order.add(i);
        }
        order.sort(java.util.Comparator.comparingDouble(key::applyAsDouble));
        return order;
    }

    private static List<List<Integer>> subsets(List<Integer> items) {
        List<List<Integer>> all = new ArrayList<>();
        for (int mask = 0; mask < 1 << items.size(); mask++) {
            List<Integer> one = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                if ((mask & 1 << i) != 0) {
                    one.add(items.get(i));
                }
            }
            all.add(one);
        }
        return all;
    }
}
