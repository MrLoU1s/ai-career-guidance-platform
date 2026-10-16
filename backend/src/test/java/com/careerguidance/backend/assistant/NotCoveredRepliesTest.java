package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

import tools.jackson.databind.json.JsonMapper;

/**
 * The reply to an uncovered question (item T2): always the fixed reply first; then, from data and with no model call,
 * the topics the question came near and the page that does the job. The real document register and the real fixed reply
 * are used; the passages and similarities are invented.
 */
class NotCoveredRepliesTest {

    private static final Path DATASETS = Path.of("../datasets");
    private static final double THRESHOLD = 0.60;

    private final NotCoveredReply base = NotCoveredReply.load(DATASETS, JsonMapper.builder().build());
    private final NotCoveredReplies replies = new NotCoveredReplies(base, DocumentRegister.load(DATASETS), THRESHOLD, 0.10);

    private static RetrievedPassage passage(String documentId, double similarity) {
        return new RetrievedPassage(documentId + "#s#0", documentId, "Title", "text", 1, similarity);
    }

    private static Retrieval nothingCleared(RetrievedPassage... considered) {
        return new Retrieval(List.of(), "0.3.3", List.of(considered));
    }

    private static final Detection ASK = Detection.fallback();

    @Test
    void aQuestionFarFromEverythingGetsTheFixedReplyAloneButNotesTheNearestCategory() {
        Reply reply = replies.compose(nothingCleared(passage("cv-content", 0.31), passage("star-method", 0.22)), ASK);

        assertThat(reply.text()).isEqualTo(base.text());
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("covered", false).containsEntry("nearest_category", "cv-preparation");
    }

    @Test
    void aQuestionJustBelowTheThresholdNamesTheTwoNearestTopicsAtMost() {
        Reply reply = replies.compose(nothingCleared(passage("cv-content", 0.57), passage("cv-structure", 0.56),
                passage("star-method", 0.53), passage("profile-c001", 0.52)), ASK);

        assertThat(reply.text()).isEqualTo(base.text()
                + " The closest to what you asked is preparing a CV and interview practice.");
    }

    @Test
    void aMessageAboutAModuleThePlatformHasIsPointedToItsPage() {
        Retrieval far = nothingCleared(passage("cv-content", 0.20));

        assertThat(replies.compose(far, new Detection(Intent.RECOMMEND, Detection.Source.VOTE, 0.7, 0.1)).text())
                .endsWith("That sounds like a question for the Recommendations page, which suggests careers from your "
                        + "profile.");
        assertThat(replies.compose(far, new Detection(Intent.CV_HELP, Detection.Source.VOTE, 0.7, 0.1)).text())
                .endsWith("the CV Review page, which reviews a CV you upload.");
        assertThat(replies.compose(far, new Detection(Intent.PROFILE_UPDATE, Detection.Source.VOTE, 0.7, 0.1)).text())
                .endsWith("You can change that on the Profile page.");
    }

    @Test
    void anIntentWhoseModuleIsNotBuiltIsNotOffered() {
        Retrieval far = nothingCleared(passage("cv-content", 0.20));

        assertThat(replies.compose(far, new Detection(Intent.INTERVIEW, Detection.Source.VOTE, 0.7, 0.1)).text())
                .isEqualTo(base.text());
    }

    @Test
    void theTopicAndThePageAreBothGivenWhenBothApply() {
        Reply reply = replies.compose(nothingCleared(passage("cv-content", 0.55)),
                new Detection(Intent.CV_HELP, Detection.Source.VOTE, 0.7, 0.1));

        assertThat(reply.text()).startsWith(base.text()).contains("The closest to what you asked is preparing a CV.")
                .endsWith("the CV Review page, which reviews a CV you upload.");
    }
}
