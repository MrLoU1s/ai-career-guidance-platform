package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.profile.ProfileLimits;

/**
 * Reads what a student typed when asked what they are good at (item G1) as skills of the dataset. A phrase that is a skill
 * is taken as it is; a phrase near enough in meaning to one ("coding" for Programming) is offered as that skill, found by the
 * same embedding the rest of the assistant uses, in milliseconds and with no model call; any other short phrase is kept as the
 * student typed it, under the profile's own caps. The student sees the result as a card and presses Add; nothing is saved here.
 * The embeddings of the skills are kept, so a turn embeds only what was typed.
 */
@Component
public class SkillSuggestions {

    private static final Logger log = LoggerFactory.getLogger(SkillSuggestions.class);
    private static final Pattern SPLIT = Pattern.compile("\\s*(?:,|;|\\n|&|\\band\\b)\\s*", Pattern.CASE_INSENSITIVE);
    /** "I like coding", "good at maths": the lead-in is not part of the skill. */
    private static final Pattern LEAD_IN = Pattern.compile("^(?:i\\s+(?:really\\s+)?(?:like|love|enjoy|know|can do|can|do)|i\\s*am\\s+good\\s+at|i['’]m\\s+good\\s+at"
            + "|good\\s+at|my\\s+skills\\s+are|skilled\\s+(?:at|in))\\s+", Pattern.CASE_INSENSITIVE);
    private static final int MAX_PHRASES = 8;
    private static final int MAX_WORDS = 4;

    private final EntityVocabulary vocabulary;
    private final EmbeddingClient embeddings;
    private final double minSimilarity;
    private final Map<String, float[]> skillVectors = new ConcurrentHashMap<>();

    @Autowired
    public SkillSuggestions(EntityVocabulary vocabulary, EmbeddingClient embeddings, AssistantProperties settings) {
        this(vocabulary, embeddings, settings.onboarding().skillMatch());
    }

    SkillSuggestions(EntityVocabulary vocabulary, EmbeddingClient embeddings, double minSimilarity) {
        this.vocabulary = vocabulary;
        this.embeddings = embeddings;
        this.minSimilarity = minSimilarity;
    }

    /**
     * @param text what the student typed
     * @param have the skills already on the profile, which are not offered again
     * @param room how many more the profile can take
     * @return the skills to offer, in the order typed, at most {@code room}
     */
    public List<String> suggest(String text, Collection<String> have, int room) {
        List<String> known = vocabulary.current().linker().skills();
        List<String> phrases = phrases(text, ProfileLimits.MAX_SKILL_LENGTH + 20).stream()
                .map(p -> LEAD_IN.matcher(p).replaceFirst("").strip()).filter(p -> !p.isEmpty() && p.length() <= ProfileLimits.MAX_SKILL_LENGTH)
                .distinct().toList();
        Map<String, String> exact = new ConcurrentHashMap<>();
        known.forEach(skill -> exact.put(skill.toLowerCase(Locale.ROOT), skill));
        List<String> unmatched = phrases.stream().filter(p -> !exact.containsKey(p.toLowerCase(Locale.ROOT))).toList();
        Map<String, String> nearest = nearest(unmatched, known);

        List<String> offered = new ArrayList<>();
        List<String> taken = new ArrayList<>(have.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        for (String phrase : phrases) {
            String skill = exact.getOrDefault(phrase.toLowerCase(Locale.ROOT), nearest.getOrDefault(phrase, phrase));
            if (!taken.contains(skill.toLowerCase(Locale.ROOT))) {
                taken.add(skill.toLowerCase(Locale.ROOT));
                offered.add(skill);
            }
        }
        return offered.size() <= Math.max(room, 0) ? offered : offered.subList(0, Math.max(room, 0));
    }

    /** The interests named in a reply: its short phrases without a lead-in such as "I enjoy". */
    static List<String> interestPhrases(String text, int maxLength) {
        return phrases(text, maxLength + 20).stream().map(p -> LEAD_IN.matcher(p).replaceFirst("").strip())
                .filter(p -> !p.isEmpty() && p.length() <= maxLength).distinct().toList();
    }

    /** The short phrases of a reply: split at commas, semicolons, "and" and new lines; a long sentence is not one. */
    static List<String> phrases(String text, int maxLength) {
        List<String> out = new ArrayList<>();
        for (String piece : SPLIT.split(text.strip())) {
            String phrase = piece.replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "").replaceAll("\\s+", " ");
            if (!phrase.isEmpty() && phrase.length() <= maxLength && phrase.split(" ").length <= MAX_WORDS
                    && !out.contains(phrase)) {
                out.add(phrase);
            }
            if (out.size() == MAX_PHRASES) {
                break;
            }
        }
        return out;
    }

    /** For each phrase near enough to a skill of the dataset, that skill; a phrase with no near skill is absent. */
    private Map<String, String> nearest(List<String> phrases, List<String> known) {
        Map<String, String> found = new ConcurrentHashMap<>();
        if (phrases.isEmpty() || known.isEmpty()) {
            return found;
        }
        try {
            List<String> missing = known.stream().filter(skill -> !skillVectors.containsKey(skill)).toList();
            List<String> texts = new ArrayList<>(phrases);
            texts.addAll(missing);
            List<float[]> vectors = embeddings.embed(texts);
            for (int i = 0; i < missing.size(); i++) {
                skillVectors.put(missing.get(i), vectors.get(phrases.size() + i));
            }
            for (int i = 0; i < phrases.size(); i++) {
                String best = null;
                double bestSimilarity = minSimilarity;
                for (String skill : known) {
                    double similarity = cosine(vectors.get(i), skillVectors.get(skill));
                    if (similarity >= bestSimilarity) {
                        best = skill;
                        bestSimilarity = similarity;
                    }
                }
                if (best != null) {
                    found.put(phrases.get(i), best);
                }
            }
        } catch (RuntimeException e) {
            // the typed words are offered as they are; the student can still press Add
            log.warn("Skills not matched to the dataset's: {}", e.getMessage());
        }
        return found;
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
    }
}
