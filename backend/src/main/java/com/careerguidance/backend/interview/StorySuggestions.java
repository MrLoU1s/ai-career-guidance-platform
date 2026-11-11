package com.careerguidance.backend.interview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.careerguidance.backend.cvcoaching.CoachingSteps;
import com.careerguidance.backend.knowledge.EmbeddingClient;

/**
 * Which of the stories a practice session told are suggested to the student (Sprint 8E.9; Decision 138; sprint-8e-specification.md,
 * "Stories", rules 3 and 4): at most three, the strongest first as the model returned them, and none that says the same as a story the
 * student already has, kept or waiting, or as one already chosen here.
 *
 * <p>"Says the same" is judged with the local encoder, with no model call and nothing leaving the server: two stories whose embeddings
 * are at least {@code threshold} alike are one story. When the encoder is not answering, only a story that reads the same once case,
 * punctuation and spacing are set aside is dropped, so a session still gets its suggestions.
 */
public final class StorySuggestions {

    /** The most stories one practice session suggests. */
    public static final int MAX = 3;
    /** How alike two stories' embeddings must be to count as the same story; a setting to start from, not a measured one. */
    public static final double SAME = 0.90;

    private static final Logger log = LoggerFactory.getLogger(StorySuggestions.class);

    private StorySuggestions() {
    }

    /**
     * @param candidates the stories the session told, strongest first
     * @param existing the stories the student already has, kept or waiting
     * @param encoder the local encoder, or null to compare by words alone
     */
    public static List<String> choose(List<String> candidates, List<String> existing, EmbeddingClient encoder, double threshold) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = null;
        if (encoder != null) {
            try {
                List<String> texts = new ArrayList<>(candidates);
                texts.addAll(existing);
                vectors = encoder.embed(texts);
                if (vectors == null || vectors.size() != texts.size()) {
                    vectors = null;
                }
            } catch (RuntimeException e) {
                // the encoder's message could quote a story, so only its type is logged
                log.info("Stories were compared by their words: the encoder did not answer ({}).", e.getClass().getSimpleName());
            }
        }
        List<String> chosen = new ArrayList<>();
        List<Integer> chosenAt = new ArrayList<>();
        for (int i = 0; i < candidates.size() && chosen.size() < MAX; i++) {
            String candidate = candidates.get(i);
            boolean same = false;
            for (int j = 0; j < existing.size() && !same; j++) {
                same = sameWords(candidate, existing.get(j))
                        || (vectors != null && CoachingSteps.cosine(vectors.get(i), vectors.get(candidates.size() + j)) >= threshold);
            }
            for (int k = 0; k < chosen.size() && !same; k++) {
                same = sameWords(candidate, chosen.get(k))
                        || (vectors != null && CoachingSteps.cosine(vectors.get(i), vectors.get(chosenAt.get(k))) >= threshold);
            }
            if (!same) {
                chosen.add(candidate);
                chosenAt.add(i);
            }
        }
        return List.copyOf(chosen);
    }

    /** Whether two stories read the same once case, punctuation and spacing are set aside. */
    static boolean sameWords(String a, String b) {
        return plain(a).equals(plain(b));
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
