package com.careerguidance.backend.interview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.cvcoaching.CoachingModel;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Requirement;
import com.careerguidance.backend.cvcoaching.CoachingSteps.StepFailed;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.RetrievalService;

import tools.jackson.databind.json.JsonMapper;

/**
 * Decision 158, B3: interview practice plans more questions than it asks, so one weak batch of points no longer fails a session, and
 * says why points were dropped in counts. The planner runs here with a stand-in model, stand-in embeddings and an empty knowledge
 * base; nothing leaves the process and nothing is read from a database.
 */
class InterviewPlanningTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path DATASETS = Path.of("..", "datasets");

    /** Six asked, five the least that is kept, eight planned; no web search. */
    private static InterviewProperties limits() {
        return new InterviewProperties(6, 5, 8, 6000, 2, 0, 3, 4000, 1500, List.of("star-method"), Duration.ofMinutes(10));
    }

    private static final class Canned implements CoachingModel {
        final List<String> rules = new ArrayList<>();
        private final String reply;

        Canned(String reply) {
            this.reply = reply;
        }

        @Override
        public String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            rules.add(messages.get(0).content());
            return reply;
        }
    }

    private static InterviewPlanner planner(Canned model) {
        EmbeddingClient embeddings = texts -> texts.stream().map(t -> new float[] {1f}).toList();
        RetrievalService retrieval = mock(RetrievalService.class);
        when(retrieval.passagesOfDocuments(anyList(), any(), any())).thenReturn(List.of());
        return new InterviewPlanner(model, new GenerationGuard(4, 4), null, embeddings, retrieval, null, null, null, limits());
    }

    private static final InterviewPlanner.Career CAREER = new InterviewPlanner.Career("C001", "Software Engineer", "2512-12", "Builds software.",
            List.of("Programming"), List.of("Computers"), List.of("Git"), List.of("Writing code"));

    /** Eight planned questions: a motivation question, then behavioural and technical ones. */
    private static List<Map<String, Object>> plan(int count) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("id", "Q" + i);
            q.put("type", i == 1 ? "motivation" : i % 2 == 0 ? "behavioural" : "technical");
            q.put("format", "competency");
            q.put("requirement", null);
            q.put("text", "Question number " + i + " as an interviewer would ask it.");
            out.add(q);
        }
        return out;
    }

    /** A reply that gives {@code good} of the questions two cited points each and the rest one point with no source. */
    private static String reply(int count, Set<Integer> weak) {
        StringBuilder out = new StringBuilder("{\"questions\": [");
        for (int i = 1; i <= count; i++) {
            if (i > 1) {
                out.append(',');
            }
            out.append("{\"question\": \"Q").append(i).append("\", \"points\": [");
            if (weak.contains(i)) {
                out.append("{\"point\": \"Explains one thing about it\", \"sources\": []}");
            } else {
                out.append("{\"point\": \"Explains the first thing about question ").append(i).append("\", \"sources\": [\"C\"]},")
                        .append("{\"point\": \"Names the second thing about question ").append(i).append("\", \"sources\": [\"C\"]}");
            }
            out.append("]}");
        }
        return out.append("]}").toString();
    }

    @Test
    void theBlueprintAsksForEveryQuestionTheSessionMayHold() {
        Canned model = new Canned("{\"questions\": []}");
        InterviewFormats.Field field = InterviewFormats.load(DATASETS, JSON).fieldOf("2512-12").orElseThrow();

        assertThatThrownBy(() -> planner(model).blueprint(7L, CAREER, field, List.of(), null, null)).isInstanceOf(StepFailed.class);
        assertThat(model.rules).isNotEmpty().allSatisfy(r -> assertThat(r).contains("8 questions in the order an interviewer would ask them"));
    }

    @Test
    void aSessionStillPreparesWhenSomeQuestionsLoseTheirPointsAndItAsksTheFirstSixThatKeepThem() {
        // three of the eight lose theirs: five keep them, which is the least a session may be (min-questions)
        Canned model = new Canned(reply(8, Set.of(3, 5, 7)));

        InterviewPlanner.Points points = planner(model).points(7L, CAREER, List.<Requirement>of(), plan(8), null, null);

        assertThat(points.questions()).hasSize(5);
        assertThat(points.questions()).extracting(q -> q.get("id")).containsExactly("Q1", "Q2", "Q3", "Q4", "Q5");
        assertThat(points.questions().get(2).get("text")).isEqualTo("Question number 4 as an interviewer would ask it.");
        assertThat(model.rules).hasSize(1);
    }

    @Test
    void withEveryQuestionKeptTheSessionAsksTheFirstSixAndTheTwoAfterThemWereTheCushion() {
        InterviewPlanner.Points points = planner(new Canned(reply(8, Set.of()))).points(7L, CAREER, List.<Requirement>of(), plan(8), null, null);

        assertThat(points.questions()).hasSize(6);
        assertThat(points.questions().get(5).get("text")).isEqualTo("Question number 6 as an interviewer would ask it.");
    }

    @Test
    void tooManyQuestionsLosingTheirPointsStillFailsTheSessionAfterOneMoreTry() {
        Canned model = new Canned(reply(8, Set.of(2, 3, 4, 5)));

        assertThatThrownBy(() -> planner(model).points(7L, CAREER, List.<Requirement>of(), plan(8), null, null))
                .isInstanceOf(StepFailed.class);
        assertThat(model.rules).as("written once more, then fails").hasSize(2);
    }

    @Test
    void aQuestionOnTheStudentsOwnProjectIsAskedInAdditionToTheSix() {
        List<Map<String, Object>> asked = new ArrayList<>(plan(6));
        for (int i = 7; i <= 8; i++) {
            Map<String, Object> q = new LinkedHashMap<>(plan(8).get(i - 1));
            q.put("id", "P" + (i - 6));
            q.put("project", Map.of("source", "E" + (i - 6)));
            asked.add(q);
        }

        List<Map<String, Object>> kept = InterviewPlanner.firstThatPass(asked, 6);
        assertThat(kept).hasSize(8);
        // seven plain questions passed and two on projects: the seventh plain one is the cushion and goes
        List<Map<String, Object>> more = new ArrayList<>(plan(7));
        more.addAll(asked.subList(6, 8));
        assertThat(InterviewPlanner.firstThatPass(more, 6)).hasSize(8).extracting(q -> q.get("id"))
                .doesNotContain("Q7").contains("Q6");
    }

    @Test
    void thePlanLeavesRoomForTheProjectQuestionsWithinTheMostASessionHolds() {
        InterviewPlanner planner = planner(null);

        assertThat(planner.leavingRoomFor(plan(8), 0)).hasSize(8);
        assertThat(planner.leavingRoomFor(plan(8), 1)).hasSize(7);
        assertThat(planner.leavingRoomFor(plan(8), 2)).hasSize(6);
        assertThat(planner.leavingRoomFor(plan(5), 2)).hasSize(5);
    }

    /** Q1 motivation, then behavioural questions, with these numbers technical or situational. */
    private static List<Map<String, Object>> planWithTechnical(int... technical) {
        List<Map<String, Object>> out = plan(8);
        for (Map<String, Object> q : out) {
            q.put("type", "Q1".equals(q.get("id")) ? "motivation" : "behavioural");
        }
        for (int n : technical) {
            out.get(n - 1).put("type", n == 8 ? "situational" : "technical");
        }
        return out;
    }

    @Test
    void cuttingTheCushionNeverTakesTheOnlyTechnicalOrSituationalQuestionOrTheMotivationOne() {
        InterviewPlanner planner = planner(null);

        // the only technical questions are the last two: the last of them goes, and a behavioural one with it, not the lone technical one
        assertThat(planner.leavingRoomFor(planWithTechnical(7, 8), 2)).extracting(q -> q.get("id"))
                .containsExactly("Q1", "Q2", "Q3", "Q4", "Q5", "Q7");
        // the only one is the last: it stays and the behavioural ones before it go
        assertThat(planner.leavingRoomFor(planWithTechnical(8), 2)).extracting(q -> q.get("id"))
                .containsExactly("Q1", "Q2", "Q3", "Q4", "Q5", "Q8");
        // the same when the questions that kept their points are cut to six
        assertThat(InterviewPlanner.firstThatPass(planWithTechnical(8), 6)).extracting(q -> q.get("id"))
                .containsExactly("Q1", "Q2", "Q3", "Q4", "Q5", "Q8");
        // a plan that holds none to begin with is not blocked from being cut
        assertThat(InterviewPlanner.firstThatPass(planWithTechnical(), 6)).hasSize(6);
    }

    @Test
    void whyPointsWereDroppedIsCountedByReasonCodeAndCarriesNoText() {
        String reply = """
                {"questions": [
                  {"question": "Q1", "points": [
                    {"point": "Explains how a join is chosen", "sources": ["C"]},
                    {"point": "Explains how a join is chosen", "sources": ["C"]},
                    {"point": "Names the cost of a full scan", "sources": ["C"]},
                    {"point": "Short", "sources": ["C"]},
                    {"point": "Has no source at all here", "sources": ["Z9"]},
                    {"point": "I would write the query first", "sources": ["C"]},
                    {"point": "Says \\"it depends\\" and stops", "sources": ["C"]}]},
                  {"question": "Q2", "points": [{"point": "Only the one point is made", "sources": ["C"]}]}]}""";
        Map<String, Integer> dropped = new java.util.TreeMap<>();

        List<Map<String, Object>> kept = planner(null).checkPoints(JSON.readTree(reply), plan(3), Set.of("C"), dropped);

        assertThat(kept).extracting(q -> q.get("id")).containsExactly("Q1");
        assertThat(dropped).containsExactlyInAnyOrderEntriesOf(Map.of("DUPLICATE", 1, "TOO_SHORT", 1, "NO_SOURCE", 1, "FIRST_PERSON", 1,
                "QUOTATION", 1, "TOO_FEW_POINTS", 1, "NO_REPLY", 1));
        assertThat(dropped.toString()).doesNotContain("join").doesNotContain("query").doesNotContain("depends");
    }

    @Test
    void aSessionThatCouldNotBePreparedIsLeftOutOfThePastSessions() {
        Map<String, Object> done = Map.of("interviewSessionId", 1L, "status", "READY");
        Map<String, Object> failed = Map.of("interviewSessionId", 2L, "status", "FAILED");
        Map<String, Object> preparing = Map.of("interviewSessionId", 3L, "status", "PREPARING");

        assertThat(InterviewSessions.withoutFailed(List.of(preparing, failed, done))).containsExactly(preparing, done);
        assertThat(InterviewSessions.withoutFailed(List.of(failed))).isEmpty();
    }
}
