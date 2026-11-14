package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.picture.FieldStrands;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.recommendation.CareerDirections.Direction;
import com.careerguidance.backend.recommendation.CareerDirections.Nearest;

import tools.jackson.databind.json.JsonMapper;

/**
 * Decision 147: a direction beyond the catalogue gains {@code reasons} and {@code field} when it is read, by rule, with no model and
 * nothing stored. Reasons are at most two strand labels the nearest catalogue careers carry and the student wants (the rule of
 * {@link PictureScorer#matchingStrands}); the field is the one most of those careers share, null when none has one.
 */
class CareerDirectionsReadingsTest {

    private static final FieldStrands STRANDS = FieldStrands.load(Path.of("../datasets"), JsonMapper.builder().build());

    /** Every career of the real strand file, and the field of its main strand (a stand-in for the code-derived field the service reads). */
    private static final Map<String, String> FIELDS = new LinkedHashMap<>();
    private static List<String> careerIds;

    static {
        careerIds = STRANDS.careers().keySet().stream().toList();
        for (String id : careerIds) {
            String first = STRANDS.strandsOf(id).get(0);
            FIELDS.put(id, STRANDS.fieldOfStrand(first).orElseThrow().id());
        }
    }

    private static Direction direction(List<String> nearestIds) {
        return new Direction("A direction", "Why.", "How.", nearestIds.stream().map(id -> new Nearest(id, id)).toList());
    }

    private static PictureScorer.StrandWeights wanting(List<String> strandIds, double weight) {
        Map<String, Double> net = new LinkedHashMap<>();
        strandIds.forEach(s -> net.put(s, weight));
        return new PictureScorer.StrandWeights(net, weight * strandIds.size());
    }

    @Test
    void reasonsNameAtMostTwoWantedStrandsOfTheNearestCareersWithTheirFieldAndNeverAnAvoidedOne() {
        String a = careerIds.stream().filter(id -> STRANDS.strandsOf(id).size() >= 2).findFirst().orElseThrow();
        List<String> tags = STRANDS.strandsOf(a);
        // wants the first two strands, avoids the third when there is one
        Map<String, Double> net = new LinkedHashMap<>();
        net.put(tags.get(0), 2.0);
        net.put(tags.get(1), 1.0);
        PictureScorer.StrandWeights wanted = new PictureScorer.StrandWeights(net, 3.0);

        Direction read = CareerDirections.withReadings(direction(List.of(a)), wanted, STRANDS, FIELDS);

        assertThat(read.reasons()).containsExactly(STRANDS.labelWithField(tags.get(0)), STRANDS.labelWithField(tags.get(1)));

        Map<String, Double> against = new LinkedHashMap<>();
        against.put(tags.get(0), -2.0);
        against.put(tags.get(1), 1.0);
        Direction avoided = CareerDirections.withReadings(direction(List.of(a)), new PictureScorer.StrandWeights(against, 1.0), STRANDS,
                FIELDS);
        assertThat(avoided.reasons()).containsExactly(STRANDS.labelWithField(tags.get(1)));
    }

    @Test
    void aStrandCarriedByTwoNearestCareersIsNamedOnceAndNoMoreThanTwoAreNamed() {
        List<String> all = STRANDS.strands().stream().map(FieldStrands.Strand::id).toList();
        // the student wants every strand there is; the line still has two
        Direction read = CareerDirections.withReadings(direction(careerIds.subList(0, 3)), wanting(all, 1.0), STRANDS, FIELDS);
        assertThat(read.reasons()).hasSizeLessThanOrEqualTo(2).doesNotHaveDuplicates();
        assertThat(read.reasons()).isNotEmpty().allSatisfy(label -> assertThat(label).contains(", within "));
    }

    @Test
    void noWantedStrandGivesNoReasonsAndOnlyTheFieldRemains() {
        Direction read = CareerDirections.withReadings(direction(careerIds.subList(0, 2)), PictureScorer.StrandWeights.NONE, STRANDS,
                FIELDS);
        assertThat(read.reasons()).isEmpty();
        assertThat(read.field()).isNotNull();
        assertThat(read.title()).isEqualTo("A direction");
    }

    @Test
    void theFieldIsTheOneMostNearestCareersShareAndNullWhenNoneHasOne() {
        Map<String, String> fields = Map.of("A", "health", "B", "computing", "C", "computing");
        assertThat(CareerDirections.commonField(List.of("A", "B", "C"), fields)).isEqualTo("computing");
        // a tie goes to the earliest nearest career that has a field
        assertThat(CareerDirections.commonField(List.of("A", "B"), fields)).isEqualTo("health");
        assertThat(CareerDirections.commonField(List.of("X", "Y"), fields)).isNull();
        assertThat(CareerDirections.commonField(List.of(), fields)).isNull();
    }

    @Test
    void aDirectionWithNoNearestCareerHasNeitherReasonsNorField() {
        Direction read = CareerDirections.withReadings(direction(List.of()), wanting(List.of("computing.ai-data"), 1.0), STRANDS, FIELDS);
        assertThat(read.reasons()).isEmpty();
        assertThat(read.field()).isNull();
    }
}
