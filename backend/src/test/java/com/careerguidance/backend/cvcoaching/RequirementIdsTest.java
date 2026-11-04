package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** Sprint 8B, item 8B.3 (ledger V-45(1)): the requirement ids the model sees never reach what a project or a rewrite shows. */
class RequirementIdsTest {

    private static final Map<String, String> WORDS = Map.of("R1", "a degree in a numerate subject", "R2", "SQL");

    @Test
    void anIdWithItsWordsKeepsTheWordsAnIdInBracketsGoesAndABareIdBecomesItsWords() {
        assertThat(CoachingSteps.withoutRequirementIds("This meets R1 (a degree in a numerate subject) by showing your statistics modules.",
                WORDS)).isEqualTo("This meets a degree in a numerate subject by showing your statistics modules.");
        assertThat(CoachingSteps.withoutRequirementIds("A dashboard that proves your SQL (R2).", WORDS))
                .isEqualTo("A dashboard that proves your SQL.");
        assertThat(CoachingSteps.withoutRequirementIds("It speaks to R2 directly.", WORDS)).isEqualTo("It speaks to SQL directly.");
    }

    @Test
    void textWithNoIdOfThisRunIsLeftAsItWas() {
        assertThat(CoachingSteps.withoutRequirementIds("Use R and Python; report R3 values.", WORDS))
                .isEqualTo("Use R and Python; report R3 values.");
        assertThat(CoachingSteps.withoutRequirementIds("", WORDS)).isEmpty();
    }
}
