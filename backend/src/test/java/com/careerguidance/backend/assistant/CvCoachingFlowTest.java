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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.unit.DataSize;

import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.cvcoaching.CoachingProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G4 on coaching runs (Decision 98): a conversation about one of the student's own coaching runs. That the run is read for the
 * token's student only, how it reaches the prompt, that the nearest CV-guidance passages are used whatever their similarity, and that
 * an answer which writes new lines for the student's CV is replaced. The model and the database are stood in for.
 */
class CvCoachingFlowTest {

    private static final long STUDENT = 7L;
    private static final String CV = "Built a school website with HTML and CSS. Led the debate club for two years.";
    private static final String PARTS = """
            {"requirements":{"status":"done","items":[{"id":"R1","text":"HTML and CSS","kind":"tool","need":"required","quote":"x"},
              {"id":"R2","text":"SQL [databases]","kind":"tool","need":"required","quote":"y"}]},
             "evidence":{"status":"done","items":[{"requirement":"R1","status":"shown","quotes":["Built a school website with HTML and CSS."],"note":""},
              {"requirement":"R2","status":"missing","quotes":[],"note":""}]},
             "projects":{"status":"done","items":[{"requirement":"R2","title":"A county budget database"}]},
             "rewrites":{"status":"done","items":[{"original":"Led the debate club for two years.","rewrite":"Led the school debate club for two years, coaching [add the number] members."}]}}""";

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final FlowWriter guidance = mock(FlowWriter.class);
    private CvCoachingFlow flow;

    @BeforeEach
    void aFlowOverOneRun() {
        CoachingProperties properties = new CoachingProperties(DataSize.ofMegabytes(5), 8, 20, 3000, 30, 20000, 15, 3, 4, 5, 4000,
                List.of("cv-content", "cv-structure"), Duration.ofMinutes(10));
        flow = new CvCoachingFlow(jdbc, JsonMapper.builder().build(), retrieval, guidance, properties,
                RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build()));
        Map<String, Object> row = new HashMap<>(Map.of("coaching_run_id", 5L, "career_id", "C064", "title", "Information Security Analyst",
                "cv_text", CV, "parts", PARTS));
        row.put("job_title", "Junior web developer, Nairobi");
        when(jdbc.queryForList(anyString(), eq(5L), eq(STUDENT))).thenReturn(List.of(row));
        when(retrieval.kbVersion()).thenReturn("v");
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply("Start with the database project [1].", new Grounding("v",
                List.of())));
    }

    private TurnContext turn(String said, String goal) {
        ConversationState state = ConversationState.empty().inFlow(CvCoachingFlow.NAME, null, goal);
        return new TurnContext(STUDENT, 1L, said, List.of(), state, List.of(new float[] {1f}), null, TurnListener.NONE);
    }

    private static RetrievedPassage passage(String key, double similarity) {
        return new RetrievedPassage(key, "cv-content", "t", "text " + key, 99, similarity);
    }

    @SuppressWarnings("unchecked")
    private static List<String> buttons(Reply reply) {
        return ((List<Map<String, Object>>) reply.meta().get("actions")).stream().map(a -> (String) a.get("label")).toList();
    }

    @Test
    void aConversationAboutARunOpensWithItsJobAndStartsInTheFlowWithTheRunAndItsCareerNamed() {
        Reply reply = flow.begin(STUDENT, 5L);

        assertThat(reply.text()).contains("I have your CV coaching for Junior web developer, Nairobi open")
                .endsWith("I don't write new lines for your CV.");
        assertThat(reply.state().flow()).isEqualTo("cv-coaching");
        assertThat(reply.state().goal()).isEqualTo("coaching-run:5");
        assertThat(reply.state().focusCareerId()).isEqualTo("C064");
        assertThat(buttons(reply)).contains(CvCoachingFlow.FIRST, CvCoachingFlow.STOP);
    }

    @Test
    void anotherStudentsRunIsNotFoundAndNeitherIsAMissingId() {
        assertThatThrownBy(() -> flow.begin(8L, 5L)).isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> flow.begin(STUDENT, null)).isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> flow.begin(STUDENT, 6L)).isInstanceOf(ConversationNotFoundException.class);
    }

    @Test
    void theNearestFiveGuidancePassagesAreUsedWhateverTheirSimilarityAndTheRunReachesThePromptCleaned() {
        List<RetrievedPassage> all = List.of(passage("a", 0.10), passage("b", 0.30), passage("c", 0.20), passage("d", 0.05),
                passage("e", 0.40), passage("f", 0.35), passage("g", 0.01));
        when(retrieval.passagesOfDocuments(eq(List.of("cv-content", "cv-structure")), eq(null), any())).thenReturn(all);

        Reply reply = flow.handle(turn("What should I work on first?", "coaching-run:5"));

        ArgumentCaptor<Retrieval> used = ArgumentCaptor.forClass(Retrieval.class);
        ArgumentCaptor<String> block = ArgumentCaptor.forClass(String.class);
        verify(guidance).coach(any(), used.capture(), block.capture());
        verify(jdbc).queryForList(anyString(), eq(5L), eq(STUDENT));
        assertThat(used.getValue().passages()).extracting(RetrievedPassage::passageKey).containsExactly("e", "f", "b", "c", "a");
        assertThat(block.getValue()).contains("Job: Junior web developer, Nairobi.").contains("- HTML and CSS: shown")
                .contains("- SQL databases: not shown yet").contains("Suggested project: A county budget database")
                .contains("Checked rewrite of the student's line").doesNotContain("[").doesNotContain("]");
        assertThat(reply.text()).isEqualTo("Start with the database project [1].");
    }

    @Test
    void anAnswerThatPutsNewWordsInQuotationMarksIsWritingTheCvAndIsReplaced() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply(
                "Try: \"Designed and built the school website used by four hundred students\" instead.", new Grounding("v", List.of())));

        Reply reply = flow.handle(turn("Rewrite my first line", "coaching-run:5"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.WRITES_CV);
        assertThat(reply.meta()).containsEntry("rewrite_dropped", true);
    }

    @Test
    void anAnswerThatQuotesTheStudentsOwnLineOrTheRunsCheckedRewriteIsNotWritingTheCv() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply("Use the checked rewrite \"Led the school debate club for two "
                + "years, coaching [add the number] members.\" in place of \"Led the debate club for two years.\"",
                new Grounding("v", List.of())));

        assertThat(flow.handle(turn("Which rewrite?", "coaching-run:5")).text()).startsWith("Use the checked rewrite");
    }

    @Test
    void anAnswerWithAScoreOrAHiringChanceIsReplacedByTheSentenceAboutMarks() {
        when(guidance.coach(any(), any(), any())).thenReturn(new Reply("Your CV would score 7 out of 10.", new Grounding("v", List.of())));

        Reply reply = flow.handle(turn("How good is it?", "coaching-run:5"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.WORDING);
        assertThat(reply.meta()).containsEntry("wording_dropped", true).doesNotContainKey("rewrite_dropped");
    }

    @Test
    void theStudentCanLeaveTheFlow() {
        Reply reply = flow.handle(turn("Stop discussing my coaching", "coaching-run:5"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.STOPPED);
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        verify(guidance, never()).coach(any(), any(), any());
    }

    @Test
    void aRunThatIsGoneEndsTheFlowWithAFixedSentence() {
        Reply reply = flow.handle(turn("Explain", "coaching-run:6"));

        assertThat(reply.text()).isEqualTo(CvCoachingFlow.GONE);
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
    }
}
