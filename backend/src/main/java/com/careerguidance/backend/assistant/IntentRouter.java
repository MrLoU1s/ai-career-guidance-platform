package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.ModelUnavailableException;

/**
 * Works out what a message is trying to achieve (design record, item U1), with no model call. Two layers:
 * <ol>
 * <li>keyword rules, for the two intents whose handling is a fixed reply or a safety message (distress, pay and
 *     demand), where missing a message costs more than reacting to one too many;</li>
 * <li>a vote of the example phrases: each intent's phrases are embedded once at start-up and averaged into a centroid,
 *     and the message's own embedding (the vector retrieval needs anyway) goes to the nearest centroid, provided it is
 *     close enough and clearly nearer than the next one. Otherwise the intent is {@link Intent#ASK}, today's path, so a
 *     wrong guess costs no more than the assistant did before.</li>
 * </ol>
 * No model is trained: the centroids are averages of vectors the frozen encoder already makes (DR-04, NFR-09).
 *
 * <p>Embeddings tell topic apart better than intent: a general question about CVs lies near the CV-help phrases. So a
 * voted intent is a reason to <em>offer</em> a module beside an answer, not to replace the answer; only the rules may
 * stand in for one.
 */
public class IntentRouter {

    private static final Logger log = LoggerFactory.getLogger(IntentRouter.class);

    /** The embedding endpoint takes a batch of 16 passages at its configured time limit (OllamaProperties). */
    private static final int BATCH = 16;

    private final IntentRules rules;
    private final EmbeddingClient embeddings;
    private final AssistantProperties.IntentSettings settings;
    private volatile Map<Intent, float[]> centroids;

    public IntentRouter(IntentRules rules, EmbeddingClient embeddings, AssistantProperties.IntentSettings settings) {
        this.rules = rules;
        this.embeddings = embeddings;
        this.settings = settings;
    }

    /**
     * Embeds the example phrases and builds the centroids. Idempotent and safe to call from several threads. A failed
     * attempt leaves the router unloaded, so the next message tries again and this one falls back to {@code ASK}.
     */
    public synchronized void load() {
        if (centroids != null || !settings.enabled()) {
            return;
        }
        Map<Intent, float[]> built = new EnumMap<>(Intent.class);
        for (var entry : rules.phrases().entrySet()) {
            List<float[]> vectors = new ArrayList<>();
            List<String> phrases = entry.getValue();
            for (int from = 0; from < phrases.size(); from += BATCH) {
                vectors.addAll(embeddings.embed(phrases.subList(from, Math.min(phrases.size(), from + BATCH))));
            }
            built.put(entry.getKey(), centroid(vectors));
        }
        centroids = built;
        log.info("Intent detection ready: {} intents, {} example phrases", built.size(),
                rules.phrases().values().stream().mapToInt(List::size).sum());
    }

    /**
     * @param message the student's message
     * @param vector the message's embedding, already made for retrieval
     */
    public Detection detect(String message, float[] vector) {
        if (!settings.enabled()) {
            return Detection.fallback();
        }
        Intent byRule = rules.matchingRule(message);
        if (byRule != null) {
            return Detection.rule(byRule);
        }
        try {
            load();
        } catch (ModelUnavailableException e) {
            log.warn("Intent examples could not be embedded; this message is treated as a question: {}", e.getMessage());
            return Detection.fallback();
        }
        Map<Intent, float[]> loaded = centroids;
        if (loaded == null) {
            return Detection.fallback();
        }
        Intent best = null;
        double first = -1;
        double second = -1;
        for (var entry : loaded.entrySet()) {
            double similarity = dot(vector, entry.getValue());
            if (similarity > first) {
                second = first;
                first = similarity;
                best = entry.getKey();
            } else if (similarity > second) {
                second = similarity;
            }
        }
        double margin = first - second;
        if (best == null || first < settings.minSimilarity() || margin < settings.margin()) {
            return new Detection(Intent.ASK, Detection.Source.FALLBACK, Math.max(first, 0), Math.max(margin, 0));
        }
        return new Detection(best, Detection.Source.VOTE, first, margin);
    }

    /** The average of unit vectors, scaled back to unit length, so a dot product with it is a cosine. */
    static float[] centroid(List<float[]> vectors) {
        float[] sum = new float[vectors.get(0).length];
        for (float[] vector : vectors) {
            float[] unit = normalised(vector);
            for (int i = 0; i < sum.length; i++) {
                sum[i] += unit[i];
            }
        }
        return normalised(sum);
    }

    private static float[] normalised(float[] vector) {
        double norm = 0;
        for (float x : vector) {
            norm += x * x;
        }
        norm = Math.sqrt(norm);
        float[] unit = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            unit[i] = norm == 0 ? 0 : (float) (vector[i] / norm);
        }
        return unit;
    }

    private static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }
}
