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
 *
 * <p>A reply is cut into phrases before anything is counted (W3, 2026-10-20: "I like spending my time learning about wildlife"
 * has nine words and gave no interest, because the check came before the lead-in was removed). Each piece loses its lead-in
 * ("I like", "I am interested in", "I want to"), its filler ("spending my time", "learning about", "explore") and a trailing
 * "well"; a piece still over {@link #MAX_WORDS} words is cut at its first preposition or clause word and kept only if the head is
 * short, so a whole sentence is still not a skill. A piece that says what the student does not want or cannot do is never
 * offered, as an interest or as a skill.
 */
@Component
public class SkillSuggestions {

    private static final Logger log = LoggerFactory.getLogger(SkillSuggestions.class);
    private static final Pattern SPLIT = Pattern.compile("\\s*(?:,|;|\\n|&|\\band\\b|[.!?]+(?=\\s|$))\\s*", Pattern.CASE_INSENSITIVE);
    /** "I like coding", "good at maths", "I want to explore": the lead-in is not part of the phrase. */
    private static final Pattern LEAD_IN = Pattern.compile("^(?:i\\s+(?:really\\s+)?(?:like|love|enjoy|know|can do|can|do)"
            + "|i\\s*am\\s+good\\s+at|i['’]m\\s+good\\s+at|good\\s+at|my\\s+skills\\s+are|skilled\\s+(?:at|in)"
            + "|i(?:\\s+am|['’]m)\\s+(?:really\\s+|also\\s+)?(?:interested\\s+in|into|passionate\\s+about|fascinated\\s+by)"
            + "|(?:interested\\s+in|passionate\\s+about)"
            + "|i\\s+(?:would\\s+)?want\\s+(?:a\\s+career\\s+to\\s+help\\s+me|to)"
            + "|i\\s+would\\s+(?:really\\s+)?like\\s+to|i['’]d\\s+(?:really\\s+)?like\\s+to)\\s+", Pattern.CASE_INSENSITIVE);
    /** "spending my time on ...": what the time is spent on is the phrase. */
    private static final Pattern SPENDING = Pattern.compile("^spending\\s+(?:(?:my|some|most\\s+of\\s+my)\\s+)?(?:free\\s+)?time\\s+"
            + "(?:(?:on|in|with)\\s+)?", Pattern.CASE_INSENSITIVE);
    /** "learning about wildlife", "explore biomes": the subject is the phrase. */
    private static final Pattern ACTIVITY = Pattern.compile("^(?:(?:learning|reading|talking|thinking|finding\\s+out)\\s+about"
            + "|learning\\s+how\\s+to"
            + "|exploring|explore|studying|researching)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRAILING = Pattern.compile("\\s+(?:(?:very|really)\\s+)?well$|\\s+a\\s+lot$|\\s+so\\s+much$|\\s+too$",
            Pattern.CASE_INSENSITIVE);
    /** What the student does not want or cannot do is never an interest or a skill (Decision 46 keeps constraints out of the ranker). */
    private static final Pattern NEGATIVE = Pattern.compile("\\b(?:don['’]?t|do\\s+not|doesn['’]?t|can['’]?t|cannot|won['’]?t|dislike|hate|"
            + "avoid|not\\s+(?:want|like|interested|good))\\b", Pattern.CASE_INSENSITIVE);
    /** Where a piece that is too long is cut first: a clause begins, and its head is what is kept. */
    private static final Pattern CLAUSE = Pattern.compile("\\s+(?:that|which|who|so|because|when|while|where|than|as)\\s+",
            Pattern.CASE_INSENSITIVE);
    /** Where it is cut next, if the head is still too long. */
    private static final Pattern PREPOSITION = Pattern.compile("\\s+(?:to|for|about|in|on|at|of|with|from|by)\\s+", Pattern.CASE_INSENSITIVE);
    /** A sentence with a verb in it ("the parks are laid out", "have a stable job") is not a topic. */
    private static final Pattern AUXILIARY = Pattern.compile("\\b(?:is|are|was|were|am|be|been|have|has|had)\\b", Pattern.CASE_INSENSITIVE);
    /** What the student wants from a career ("a well paid career", "a stable job") is not an interest or a skill. */
    private static final Pattern FROM_A_CAREER = Pattern.compile("\\b(?:career|careers|job|jobs|income|salary)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern GENERIC = Pattern.compile("^(?:(?:my|your|the|some|any)\\s+)?(?:interests?|skills?|passions?|things?|stuff|"
            + "something|anything|everything|it|them|this|that)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRONOUN_TAIL = Pattern.compile("\\b(?:it|them|this|that|these|those|him|her|me|us)$", Pattern.CASE_INSENSITIVE);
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
        List<String> offered = candidates(text, have, false);
        return offered.size() <= Math.max(room, 0) ? offered : offered.subList(0, Math.max(room, 0));
    }

    /**
     * Every skill the text names, in the order typed, none the profile has and none twice; the caller cuts it to the room it has
     * and can count what did not fit.
     *
     * @param keepTyped when a phrase is matched to a different skill of the dataset, offer what the student typed first and the
     *        skill beside it, so a word the dataset lacks ("Biology", nearest "Science") is not replaced by a broader one
     */
    public List<String> candidates(String text, Collection<String> have, boolean keepTyped) {
        List<String> known = vocabulary.current().linker().skills();
        List<String> phrases = phrases(text, ProfileLimits.MAX_SKILL_LENGTH);
        Map<String, String> exact = new ConcurrentHashMap<>();
        known.forEach(skill -> exact.put(skill.toLowerCase(Locale.ROOT), skill));
        List<String> unmatched = phrases.stream().filter(p -> !exact.containsKey(p.toLowerCase(Locale.ROOT))).toList();
        Map<String, String> nearest = nearest(unmatched, known);

        List<String> offered = new ArrayList<>();
        List<String> taken = new ArrayList<>(have.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        for (String phrase : phrases) {
            String skill = exact.getOrDefault(phrase.toLowerCase(Locale.ROOT), nearest.getOrDefault(phrase, phrase));
            List<String> wanted = keepTyped && !skill.equalsIgnoreCase(phrase) ? List.of(phrase, skill) : List.of(skill);
            for (String entry : wanted) {
                if (!taken.contains(entry.toLowerCase(Locale.ROOT))) {
                    taken.add(entry.toLowerCase(Locale.ROOT));
                    offered.add(entry);
                }
            }
        }
        return offered;
    }

    /** The interests named in a reply: its short phrases without a lead-in such as "I enjoy". */
    static List<String> interestPhrases(String text, int maxLength) {
        return phrases(text, maxLength, null);
    }

    /** As {@link #interestPhrases(String, int)}, but a piece of the reply that {@code skip} finds in it is passed over whole. */
    static List<String> interestPhrases(String text, int maxLength, Pattern skip) {
        return phrases(text, maxLength, skip);
    }

    /**
     * The student's own words with every clause that says what they do not want or cannot do left out (Decision 70(b), applied to a
     * note: a note that says "not accounting" would draw accounting careers). Clauses are cut at sentence ends, commas, semicolons,
     * new lines and "but", and the rest are joined with commas, in the order written.
     */
    static String withoutWhatIsNotWanted(String text) {
        List<String> kept = new ArrayList<>();
        for (String clause : text.split("\\s*(?:[.!?;,\\n]+|\\bbut\\b)\\s*")) {
            String clause2 = clause.replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "").replaceAll("\\s+", " ");
            if (!clause2.isEmpty() && !NEGATIVE.matcher(clause2).find()) {
                kept.add(clause2);
            }
        }
        return String.join(", ", kept);
    }

    static List<String> phrases(String text, int maxLength) {
        return phrases(text, maxLength, null);
    }

    /**
     * The short phrases of a reply: split at commas, semicolons, "and", sentence ends and new lines, each cleaned as the class
     * comment says and kept only if it then fits {@code maxLength} characters and {@link #MAX_WORDS} words.
     */
    private static List<String> phrases(String text, int maxLength, Pattern skip) {
        List<String> out = new ArrayList<>();
        for (String piece : SPLIT.split(text.strip())) {
            String phrase = skip != null && skip.matcher(piece).find() ? null : tidy(piece, maxLength);
            if (phrase != null && out.stream().noneMatch(phrase::equalsIgnoreCase)) {
                out.add(phrase);
            }
            if (out.size() == MAX_PHRASES) {
                break;
            }
        }
        return out;
    }

    /** One piece of a reply as a phrase, or null if it is not one. */
    private static String tidy(String piece, int maxLength) {
        String phrase = piece.replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "").replaceAll("\\s+", " ");
        if (phrase.isEmpty() || NEGATIVE.matcher(phrase).find()) {
            return null;
        }
        for (int i = 0; i < 3 && LEAD_IN.matcher(phrase).find(); i++) {
            phrase = LEAD_IN.matcher(phrase).replaceFirst("");
        }
        phrase = ACTIVITY.matcher(SPENDING.matcher(phrase).replaceFirst("")).replaceFirst("");
        phrase = TRAILING.matcher(phrase).replaceFirst("").strip();
        if (words(phrase) > MAX_WORDS) {
            phrase = head(phrase, CLAUSE);
        }
        if (words(phrase) > MAX_WORDS) {
            phrase = head(phrase, PREPOSITION);
            // "working on my family's farm" cut at "on" leaves a verb with no object, which is not a topic
            if (words(phrase) == 1 && phrase.toLowerCase(Locale.ROOT).endsWith("ing")) {
                return null;
            }
        }
        if (phrase.isEmpty() || words(phrase) > MAX_WORDS || phrase.length() > maxLength || GENERIC.matcher(phrase).matches()
                || PRONOUN_TAIL.matcher(phrase).find() || AUXILIARY.matcher(phrase).find() || FROM_A_CAREER.matcher(phrase).find()) {
            return null;
        }
        return phrase;
    }

    /** The part of {@code phrase} before the first match of {@code boundary}, or the whole phrase if there is none. */
    private static String head(String phrase, Pattern boundary) {
        var cut = boundary.matcher(phrase);
        return cut.find() ? phrase.substring(0, cut.start()).strip() : phrase;
    }

    private static int words(String phrase) {
        return phrase.isEmpty() ? 0 : phrase.split(" ").length;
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
