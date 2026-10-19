package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.unit.DataSize;

import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.cvreview.CvReviewProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G4: a conversation about one of the student's own CV reviews. That the review is read for the token's student only,
 * how it reaches the prompt, that the nearest CV-guidance passages are used whatever their similarity, and that an answer which
 * writes the student's CV is replaced. The model and the database are stood in for.
 */
class CvCoachingFlowTest {

    private static final long STUDENT = 7L;
    private static final String CV = "Built a school website with HTML and CSS. Led the debate club for two years.";
    private static final String FEEDBACK = """
            {"content":[{"section":"Experience","quote":"Built a school website with HTML and CSS.","change":"Say what the website was for [and who used it]."}],
             "structure":[],"presentation":[{"section":"Layout","quote":"","change":"Use one font."}],
             "relevance":[{"skill":"Programming","shown":true,"quote":"Built a school website"},{"skill":"Mathematics","shown":false,"quote":""}],
             "checks":{"produced":2,"kept":2,"quotesNotFound":0,"rewritesDropped":0,"wordingDropped":0,"skillsDowngraded":0,"labelsDropped":0}}""";

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final GuidanceFlow guidance = mock(GuidanceFlow.class);
    private CvCoachingFlow flow;

    @BeforeEach
    void aFlowOverOneReview() {
        CvReviewProperties properties = new CvReviewProperties(DataSize.ofMegabytes(5), 4, 20, 1000, 3, 2000, Duration.ofSeconds(600),
                List.of("cv-content", "cv-structure"));
        flow = new CvCoachingFlow(jdbc, JsonMapper.builder().build(), retrieval, guidance, properties,
                RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build()));
        when(jdbc.queryForList(anyString(), eq(5L), eq(STUDENT))).thenReturn(List.of(Map.of("cv_review_id", 5L, "career_id", "C014",
                "title", "Actuary", "submitted_cv", CV, "feedback", FEEDBACK)));
        when(retrieval.kbVersion()).thenReturn("v");
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply("Say what the website was for [1].", new Grounding("v", List.of())));
    }

    private TurnContext turn(String said, String goal) {
        ConversationState state = ConversationState.empty().inFlow(CvCoachingFlow.NAME, null, goal);
        return new TurnContext(STUDENT, 1L, said, List.of(), state, List.of(new float[] {1f}), Detection.rule(Intent.CV_HELP),
                Entities.NONE, null, Map.of("C014", "Actuary"), TurnListener.NONE);
    }

    private static RetrievedPassage passage(String key, double similarity) {
        return new RetrievedPassage(key, "cv-content", "t", "text " + key, 99, similarity);
    }

    @SuppressWarnings("unchecked")
    private static List<String> buttons(Reply reply) {
        return ((List<Map<String, Object>>) reply.meta().get("actions")).stream().map(a -> (String) a.get("label")).toList();
    }

    @Test
    void aConversationAboutAReviewOpensWithItAndStartsInTheFlowWithTheReviewAndItsCareerNamed() {
        Reply reply = flow.begin(STUDENT, 5L);

        assertThat(reply.text()).contains("I have your CV review for Actuary open").endsWith("I will not write lines for your CV.");
        assertThat(reply.state().flow()).isEqualTo("cv-coaching");
        assertThat(reply.state().goal()).isEqualTo("cv-review:5");
        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
        assertThat(buttons(reply)).contains(CvCoachingFlow.FIRST, CvCoachingFlow.STOP);
    }

    @Test
    void anotherStudentsReviewIsNotFoundAndNeitherIsAMissingId() {
        assertThatThrownBy(() -> flow.begin(8L, 5L)).isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> flow.begin(STUDENT, null)).isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> flow.begin(STUDENT, 6L)).isInstanceOf(ConversationNotFoundException.class);
    }

    @Test
    void theReviewIsReadForTheStudentOfTheTurnAtEveryTurn() {
        flow.handle(turn("Explain the first suggestion", "cv-review:5"));

        verify(jdbc).queryForList(anyString(), eq(5L), eq(STUDENT));
    }

    @Test
    void theNearestFiveGuidancePassagesAreUsedWhateverTheirSimilarityAndTheReviewReachesThePromptCleaned() {
        List<RetrievedPassage> all = List.of(passage("a", 0.10), passage("b", 0.30), passage("c", 0.20), passage("d", 0.05),
                passage("e", 0.40), passage("f", 0.35), passage("g", 0.01));
        when(retrieval.passagesOfDocuments(eq(List.of("cv-content", "cv-structure")), eq(null), any())).thenReturn(all);

        Reply reply = flow.handle(turn("Explain the first suggestion", "cv-review:5"));

        ArgumentCaptor<Retrieval> used = ArgumentCaptor.forClass(Retrieval.class);
        ArgumentCaptor<String> block = ArgumentCaptor.forClass(String.class);
        verify(guidance).coach(any(), used.capture(), block.capture());
        assertThat(used.getValue().passages()).extracting(RetrievedPassage::passageKey).containsExactly("e", "f", "b", "c", "a");
        assertThat(used.getValue().passages()).extracting(RetrievedPassage::rank).containsExactly(1, 2, 3, 4, 5);
        assertThat(block.getValue()).contains("Career: Actuary.").contains("Content suggestions:")
                .contains("1. Experience: Say what the website was for and who used it .")
                .contains("(the student's line: \"Built a school website with HTML and CSS.\")")
                .contains("Presentation suggestions:").contains("Programming (clearly shown); Mathematics (not clearly shown)")
                .doesNotContain("[").doesNotContain("]").doesNotContain("Structure suggestions");
        assertThat(reply.text()).isEqualTo("Say what the website was for [1].");
        assertThat(buttons(reply)).contains(CvCoachingFlow.STOP);
    }

    @Test
    void anAnswerThatPutsNewWordsInQuotationMarksIsWritingTheCvAndIsReplaced() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply(
                "Try: \"Designed and built the school website used by four hundred students\" instead.", new Grounding("v", List.of())));

        Reply reply = flow.handle(turn("Rewrite my first line", "cv-review:5"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.WRITES_CV);
        assertThat(reply.meta()).containsEntry("rewrite_dropped", true);
        assertThat(reply.grounding().passages()).isEmpty();
    }

    @Test
    void anAnswerThatQuotesTheStudentsOwnLineIsNotWritingTheCv() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply(
                "Your line \"Built a school website with HTML and CSS.\" is a good start; say what it was for.", new Grounding("v", List.of())));

        Reply reply = flow.handle(turn("Explain the first suggestion", "cv-review:5"));

        assertThat(reply.text()).startsWith("Your line");
    }

    @Test
    void anAnswerWithAScoreOrAHiringChanceIsReplacedByTheSentenceAboutMarksNotTheOneAboutWritingLines() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply("Your CV would score 7 out of 10.", new Grounding("v", List.of())));

        Reply reply = flow.handle(turn("How good is it?", "cv-review:5"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.WORDING)
                .isEqualTo("I can't put that in terms of marks or chances. Ask me about any suggestion in your review, and I will explain it.");
        assertThat(reply.meta()).containsEntry("wording_dropped", true).doesNotContainKey("rewrite_dropped");
        assertThat(reply.grounding().passages()).isEmpty();
    }

    @Test
    void anAnswerThatBothWritesALineAndUsesMarksIsReplacedByTheSentenceAboutWritingLines() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply(
                "Write \"Designed and built the school website used by four hundred students\" and you will score higher.",
                new Grounding("v", List.of())));

        assertThat(flow.handle(turn("Fix it", "cv-review:5")).text()).isEqualTo(CvCoachingFlow.WRITES_CV);
    }

    @Test
    void reviewTagsAreTakenOutOfTheAnswerBeforeTheChecksAndTheCountIsRecorded() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply(
                "Your review suggests adding the result [review]. It also says to use one font [/review] throughout [ Review ].",
                new Grounding("v", List.of())));

        Reply reply = flow.handle(turn("What should I fix first?", "cv-review:5"));

        assertThat(reply.text()).isEqualTo("Your review suggests adding the result. It also says to use one font throughout.");
        assertThat(reply.meta()).containsEntry("review_tags_removed", 3).containsEntry("flow", "cv-coaching");
    }

    @Test
    void anAnswerWithNoReviewTagRecordsNoCount() {
        Reply reply = flow.handle(turn("What should I fix first?", "cv-review:5"));

        assertThat(reply.meta()).doesNotContainKey("review_tags_removed");
    }

    @Test
    void anAnswerThatIsOnlyAReviewTagIsNotAnAnswer() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply("[review]", new Grounding("v", List.of())));

        assertThatThrownBy(() -> flow.handle(turn("What should I fix first?", "cv-review:5")))
                .isInstanceOf(com.careerguidance.backend.conversation.AnswerUnavailableException.class);
    }

    @Test
    void theTagsAreFoundInAnyCaseAndWithSpacesInsideTheBracketsAndTheSpaceLeftIsTidied() {
        CvCoachingFlow.Tidied tidied = CvCoachingFlow.removeReviewTags("Start [REVIEW] middle [ / review ] end [/Review]");

        assertThat(tidied.text()).isEqualTo("Start middle end");
        assertThat(tidied.removed()).isEqualTo(3);
        assertThat(CvCoachingFlow.removeReviewTags("Nothing here [1].").removed()).isZero();
        assertThat(CvCoachingFlow.removeReviewTags("Nothing here [1].").text()).isEqualTo("Nothing here [1].");
        assertThat(CvCoachingFlow.removeReviewTags("A [reviews] and [review it] stay.").removed()).isZero();
    }

    @Test
    void theStudentCanLeaveTheFlow() {
        Reply reply = flow.handle(turn("Stop discussing my review", "cv-review:5"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.STOPPED);
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        verify(guidance, never()).coach(any(), any(), any());
    }

    @Test
    void aReviewThatIsGoneEndsTheFlowWithAFixedSentence() {
        Reply reply = flow.handle(turn("Explain it", "cv-review:99"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.GONE);
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(flow.handle(turn("Explain it", null)).text()).isEqualTo(CvCoachingFlow.GONE);
    }
}
