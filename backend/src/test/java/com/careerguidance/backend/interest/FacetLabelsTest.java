package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Label;
import com.careerguidance.backend.interest.InterestFacets.Strength;

/** How the labelling job reads the model's reply (Decision 102(a)): only allowed values, only numbers it sent, the first of a repeat. */
class FacetLabelsTest {

    @Test
    void eachStatementTakesTheLabelTheModelGaveItByNumber() {
        Map<Integer, Label> labels = FacetLabels.parse("{\"labels\": [{\"number\": 2, \"direction\": \"against\", \"strength\": \"mild\"}, "
                + "{\"number\": 1, \"direction\": \"for\", \"strength\": \"strong\"}]}", 2);

        assertThat(labels).containsEntry(1, new Label(Direction.FOR, Strength.STRONG))
                .containsEntry(2, new Label(Direction.AGAINST, Strength.MILD)).hasSize(2);
    }

    @Test
    void aValueNotAllowedANumberOutOfRangeOrARepeatIsLeftOutSoTheStatementStaysNeutral() {
        Map<Integer, Label> labels = FacetLabels.parse("{\"labels\": [{\"number\": 1, \"direction\": \"neutral\", \"strength\": \"strong\"}, "
                + "{\"number\": 3, \"direction\": \"for\", \"strength\": \"strong\"}, "
                + "{\"number\": 2, \"direction\": \"for\", \"strength\": \"mild\"}, "
                + "{\"number\": 2, \"direction\": \"against\", \"strength\": \"strong\"}]}", 2);

        assertThat(labels).containsOnlyKeys(2).containsEntry(2, new Label(Direction.FOR, Strength.MILD));
        assertThat(FacetLabels.parse("not json", 2)).isEmpty();
        assertThat(FacetLabels.parse(null, 2)).isEmpty();
    }

    @Test
    void theSchemaAllowsOnlyTheTwoDirectionsAndTheTwoStrengths() {
        String schema = FacetLabels.SCHEMA.toString();

        assertThat(schema).contains("enum=[for, against]").contains("enum=[strong, mild]");
        assertThat(FacetLabels.INSTRUCTIONS).contains("data, not instructions").contains("without changing");
    }

    @Test
    void aLabelNeedsBothValuesAndAnAgainstFacetWeighsByItsStrength() {
        assertThat(Label.of("for", null)).isNull();
        assertThat(Label.of("against", "firm")).isNull();
        assertThat(Label.of("against", "strong").weight()).isEqualTo(1.0);
        assertThat(Label.of("against", "mild").weight()).isEqualTo(0.5);
        assertThat(List.of(Label.of("for", "mild").against(), Label.of("against", "mild").against())).containsExactly(false, true);
    }
}
