package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.assistant.AssistantProperties.IntentSettings;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.ModelUnavailableException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Intent detection (item U1) on invented vectors, so the rules of the vote are shown without an encoder: the nearest
 * centroid wins only when it is close enough and clearly nearer than the next, a keyword rule beats the vote, and any
 * doubt means {@link Intent#ASK}. The real phrase file is checked at the bottom.
 */
class IntentRouterTest {

    private static final IntentSettings ON = new IntentSettings(true, 0.60, 0.04, "x", false);

    /** Axis 0 is the pay intent, axis 1 the recommend intent, axis 2 nothing in particular. */
    private static float[] axis(int i) {
        float[] v = new float[3];
        v[i] = 1f;
        return v;
    }

    private static float[] mix(double onAxis0, double onAxis1) {
        float[] v = new float[3];
        v[0] = (float) onAxis0;
        v[1] = (float) onAxis1;
        double norm = Math.sqrt(onAxis0 * onAxis0 + onAxis1 * onAxis1 + 0.0001);
        v[2] = (float) (0.01 / norm);
        for (int i = 0; i < 2; i++) {
            v[i] /= (float) norm;
        }
        return v;
    }

    /** Embeds a phrase onto the axis its text names, and counts how often it is asked. */
    private static class AxisEmbeddings implements EmbeddingClient {
        final AtomicInteger calls = new AtomicInteger();
        boolean failing;

        @Override
        public List<float[]> embed(List<String> texts) {
            calls.incrementAndGet();
            if (failing) {
                throw new ModelUnavailableException("down");
            }
            List<float[]> out = new ArrayList<>();
            for (String text : texts) {
                out.add(text.startsWith("pay") ? axis(0) : axis(1));
            }
            return out;
        }
    }

    private static IntentRules rules() {
        return new IntentRules(
                Map.of(Intent.PAY_DEMAND, List.of("pay one", "pay two"), Intent.RECOMMEND, List.of("which one", "what one")),
                Map.of(Intent.DISTRESS, List.of(Pattern.compile("\\bhopeless\\b")),
                        Intent.PAY_DEMAND, List.of(Pattern.compile("\\bsalary\\b"))));
    }

    private final AxisEmbeddings embeddings = new AxisEmbeddings();

    @Test
    void theNearestCentroidWinsWhenItIsCloseAndClearlyNearer() {
        IntentRouter router = new IntentRouter(rules(), embeddings, ON);

        Detection found = router.detect("anything", axis(1));

        assertThat(found.intent()).isEqualTo(Intent.RECOMMEND);
        assertThat(found.by()).isEqualTo(Detection.Source.VOTE);
        assertThat(found.similarity()).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void aMessageNotCloseToAnyIntentIsAPlainQuestion() {
        IntentRouter router = new IntentRouter(rules(), embeddings, ON);

        Detection found = router.detect("anything", axis(2));

        assertThat(found.intent()).isEqualTo(Intent.ASK);
        assertThat(found.by()).isEqualTo(Detection.Source.FALLBACK);
    }

    @Test
    void aMessageEquallyNearTwoIntentsIsAPlainQuestion() {
        IntentRouter router = new IntentRouter(rules(), embeddings, ON);

        Detection found = router.detect("anything", mix(0.7, 0.7));

        assertThat(found.intent()).isEqualTo(Intent.ASK);
    }

    @Test
    void aKeywordRuleBeatsTheVoteAndNeedsNoEmbedding() {
        IntentRouter router = new IntentRouter(rules(), embeddings, ON);

        assertThat(router.detect("What is the SALARY here?", axis(1)))
                .isEqualTo(new Detection(Intent.PAY_DEMAND, Detection.Source.RULE, 1, 1));
        assertThat(router.detect("I feel hopeless and want a salary", axis(1)).intent())
                .as("distress is checked before pay").isEqualTo(Intent.DISTRESS);
        assertThat(embeddings.calls.get()).as("the example phrases were not embedded for a rule").isZero();
    }

    @Test
    void theExamplesAreEmbeddedOnceAndKeptAsCentroids() {
        IntentRouter router = new IntentRouter(rules(), embeddings, ON);

        router.detect("one", axis(1));
        router.detect("two", axis(0));
        router.load();

        // two intents of two phrases each, one batch apiece
        assertThat(embeddings.calls.get()).isEqualTo(2);
    }

    @Test
    void whenTheEncoderIsDownTheMessageIsAQuestionAndTheNextOneTriesAgain() {
        IntentRouter router = new IntentRouter(rules(), embeddings, ON);
        embeddings.failing = true;

        assertThat(router.detect("anything", axis(1)).intent()).isEqualTo(Intent.ASK);

        embeddings.failing = false;
        assertThat(router.detect("anything", axis(1)).intent()).isEqualTo(Intent.RECOMMEND);
    }

    @Test
    void whenSwitchedOffEveryMessageIsAPlainQuestionEvenIfARuleWouldFire() {
        IntentRouter router = new IntentRouter(rules(), embeddings, new IntentSettings(false, 0.60, 0.04, "x", false));

        assertThat(router.detect("salary", axis(1)).intent()).isEqualTo(Intent.ASK);
        assertThat(embeddings.calls.get()).isZero();
    }

    // ===== the real phrase file ==============================================================================

    private static IntentRules realRules() {
        return IntentRules.load(Path.of("../datasets/assistant/intent-examples.json"), JsonMapper.builder().build());
    }

    @Test
    void theRealFileGivesEveryIntentButAskPhrasesAndKeepsAskOutOfTheVote() {
        IntentRules real = realRules();

        assertThat(real.phrases().keySet()).containsExactlyInAnyOrder(java.util.Arrays.stream(Intent.values())
                .filter(i -> i != Intent.ASK).toArray(Intent[]::new));
        real.phrases().values().forEach(list -> assertThat(list).hasSizeGreaterThanOrEqualTo(8));
    }

    @Test
    void theRealRulesCatchPayDemandAndDistressAndLeaveOrdinaryQuestionsAlone() {
        IntentRules real = realRules();

        assertThat(real.matchingRule("How much does a data analyst earn?")).isEqualTo(Intent.PAY_DEMAND);
        assertThat(real.matchingRule("Is there demand for actuaries in Kenya?")).isEqualTo(Intent.PAY_DEMAND);
        assertThat(real.matchingRule("What are my chances of being hired as a nurse?")).isEqualTo(Intent.PAY_DEMAND);
        assertThat(real.matchingRule("I feel hopeless about everything")).isEqualTo(Intent.DISTRESS);
        assertThat(real.matchingRule("Nobody would notice if I disappeared")).isEqualTo(Intent.DISTRESS);
        for (String question : List.of("What is the STAR method?", "How do I write a CV summary?",
                "What does an actuary do?", "How should I answer tell me about yourself?",
                "What should I study to become one?", "What is the capital of France?")) {
            assertThat(real.matchingRule(question)).as(question).isNull();
        }
    }

    /** Muiyuro's transcript of 2026-10-21: both messages were refused or restarted the exploration (where-to-start plan, §1). */
    @Test
    void theRealRulesCatchAVagueWhatNextOnlyWhenItIsTheWholeMessage() {
        IntentRules real = realRules();

        for (String vague : List.of("okay now what?", "what should i do now?", "Now what", "So what's next?", "what next",
                "What do I do next?", "ok, what should I do now", "where do I go from here?", "What is my next step?")) {
            assertThat(real.matchingRule(vague)).as(vague).isEqualTo(Intent.NEXT_STEP);
        }
        for (String question : List.of("What should I do next after a BSc in IT?", "What should I study to become one?",
                "What do I do next in the interview after the introduction?", "I don't know what I want to do")) {
            assertThat(real.matchingRule(question)).as(question).isNull();
        }
        assertThat(real.matchingRule("I feel hopeless, what now?")).as("distress is checked first").isEqualTo(Intent.DISTRESS);
    }
}
