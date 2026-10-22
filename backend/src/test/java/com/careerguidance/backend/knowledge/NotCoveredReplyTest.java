package com.careerguidance.backend.knowledge;

import com.careerguidance.backend.RealDatasets;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class NotCoveredReplyTest {

    @Test
    void theRealRegisterNamesEveryPartInTheRuleFilesOrderWithTheCareerCount() {
        NotCoveredReply reply = NotCoveredReply.load(Path.of("../datasets"), JsonMapper.builder().build());

        assertThat(reply.text()).isEqualTo("The knowledge base doesn't cover that question yet. It covers: "
                + "preparing a CV, interview practice, overviews of economic sectors and occupational fields, "
                + "career planning, profiles of " + RealDatasets.CAREERS + " careers, and how this platform works.");
    }

    @Test
    void aPartWithNoDocumentsIsNotAdvertised() {
        NotCoveredReply reply = NotCoveredReply.build(List.of("cv-preparation", "career-planning"),
                List.of("cv-preparation", "cv-preparation"));

        assertThat(reply.text()).endsWith("It covers: preparing a CV.");
    }

    @Test
    void anUnlabelledCategoryStopsStartupRatherThanGoingUnmentioned() {
        assertThatThrownBy(() -> NotCoveredReply.build(List.of("cv-preparation", "salary-guides"),
                List.of("cv-preparation"))).isInstanceOf(IllegalStateException.class).hasMessageContaining("salary-guides");
        assertThatThrownBy(() -> NotCoveredReply.build(List.of("cv-preparation"), List.of("cv-preparation", "blogs")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("blogs");
    }
}
