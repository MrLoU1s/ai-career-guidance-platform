package com.careerguidance.backend.record;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.cvcoaching.CoachingSteps;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.record.RecordEntries.Entry;

/**
 * What the CV builder needs from the server beyond the record and the versions (Sprint 8E.7; Decision 137; sprint-8e-specification.md,
 * FR-13 rules 23 and 24). Neither part calls the language model, and nothing leaves the server: the entries that fit an advert are found
 * with the local encoder, and the advert's words are the careers data's own skills and tools that its text names.
 *
 * <p>Neither part returns a score, a percentage or a count out of a total (FR-04's rule, held for the CV's Check too): the first gives
 * the entries to tick, the second a list of words.
 */
public class CvBuilder {

    private static final Logger log = LoggerFactory.getLogger(CvBuilder.class);

    /** The most of an advert's words the Check lists, so it stays a list a student can act on. */
    static final int MAX_WORDS = 12;
    /** The fewest entries ticked beside education when the record has that many, so a new CV is never nearly empty. */
    static final int MIN_FIT = 3;
    /** How much of an advert or an entry the encoder is given. */
    static final int MAX_TEXT = 4000;

    private static final Pattern ACRONYM = Pattern.compile("^[A-Z][A-Z0-9+#]{1,7}$");

    private final JdbcTemplate jdbc;
    private final RecordEntries record;
    private final EmbeddingClient encoder;

    public CvBuilder(JdbcTemplate jdbc, RecordEntries record, EmbeddingClient encoder) {
        this.jdbc = jdbc;
        this.record = record;
        this.encoder = encoder;
    }

    /** What a new CV started "from the entries that fit the advert" holds, and whether the encoder chose them. */
    public record Fit(List<Long> entries, boolean chosen) {
    }

    /**
     * The student's entries that fit an advert (rule 24): every education entry, and of the others those nearer the advert than the
     * middle of the student's own entries, at least {@link #MIN_FIT} when there are that many; in the record's order. Skills are ranked
     * with the rest. With no advert text, or when the encoder is not answering, every entry, as a new CV always held before, and
     * {@code chosen} is false so the screen can say so.
     */
    public Fit fit(long userId, String advert) {
        List<Entry> all = record.list(userId);
        List<Long> everything = all.stream().map(Entry::id).toList();
        List<Entry> ranked = all.stream().filter(e -> !"education".equals(e.kind())).toList();
        if (advert == null || advert.isBlank() || ranked.isEmpty()) {
            return new Fit(everything, false);
        }
        List<float[]> vectors;
        try {
            List<String> texts = new ArrayList<>();
            texts.add(cut(advert));
            ranked.forEach(e -> texts.add(cut(e.asText())));
            vectors = encoder.embed(texts);
        } catch (RuntimeException e) {
            // the encoder's own message could quote what it was sent, so only its type is logged
            log.warn("The entries that fit an advert could not be ranked ({}); the new CV holds every entry.", e.getClass().getSimpleName());
            return new Fit(everything, false);
        }
        if (vectors == null || vectors.size() != ranked.size() + 1) {
            return new Fit(everything, false);
        }
        Map<Long, Double> nearness = new LinkedHashMap<>();
        for (int i = 0; i < ranked.size(); i++) {
            nearness.put(ranked.get(i).id(), CoachingSteps.cosine(vectors.get(0), vectors.get(i + 1)));
        }
        List<Long> byNearness = nearness.entrySet().stream()
                .sorted(Map.Entry.<Long, Double>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).toList();
        int keep = Math.min(ranked.size(), Math.max(MIN_FIT, (ranked.size() + 1) / 2));
        Set<Long> in = new LinkedHashSet<>(byNearness.subList(0, keep));
        List<Long> entries = all.stream().filter(e -> "education".equals(e.kind()) || in.contains(e.id())).map(Entry::id).toList();
        return new Fit(entries, true);
    }

    /**
     * The words of an advert the Check lists (rule 23): the skills and tools of the careers data that the advert's own text names, as
     * the advert writes them, in the order they first appear, at most {@link #MAX_WORDS}. The screen marks which of them the CV holds.
     * An empty list when the advert names none.
     */
    public List<String> advertWords(String advert) {
        if (advert == null || advert.isBlank()) {
            return List.of();
        }
        Set<String> candidates = new LinkedHashSet<>();
        jdbc.query("SELECT required_skills, tools FROM career_records WHERE status = 'active' ORDER BY career_id", rs -> {
            for (String column : List.of(rs.getString("required_skills"), rs.getString("tools"))) {
                for (String name : column.split(";")) {
                    String term = name.strip();
                    if (term.length() < 2) {
                        continue;
                    }
                    candidates.add(term);
                    // "Structured query language SQL" is written "SQL" in an advert, and "Microsoft Excel" as "Excel"
                    for (String token : term.split("\\s+")) {
                        if (ACRONYM.matcher(token).matches()) {
                            candidates.add(token);
                        }
                    }
                    if (term.startsWith("Microsoft ") && term.split("\\s+").length == 2) {
                        candidates.add(term.substring("Microsoft ".length()));
                    }
                }
            }
        });
        String lower = advert.toLowerCase(Locale.ROOT);
        Map<String, Integer> found = new LinkedHashMap<>();
        for (String term : candidates) {
            int at = indexOfWord(lower, term.toLowerCase(Locale.ROOT));
            if (at >= 0 && found.keySet().stream().noneMatch(term::equalsIgnoreCase)) {
                found.put(advert.substring(at, at + term.length()), at);
            }
        }
        List<String> words = found.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).toList();
        // a longer name that holds a shorter one ("Microsoft Excel" and "Excel") is listed once, as the longer
        List<String> kept = new ArrayList<>();
        for (String word : words) {
            String w = word.toLowerCase(Locale.ROOT);
            if (words.stream().noneMatch(other -> other.length() > word.length() && indexOfWord(other.toLowerCase(Locale.ROOT), w) >= 0)) {
                kept.add(word);
            }
        }
        return kept.size() > MAX_WORDS ? List.copyOf(kept.subList(0, MAX_WORDS)) : List.copyOf(kept);
    }

    /** Where {@code term} stands in {@code text} as whole words, or -1; both in lower case. */
    static int indexOfWord(String text, String term) {
        int from = 0;
        while (true) {
            int at = text.indexOf(term, from);
            if (at < 0) {
                return -1;
            }
            int end = at + term.length();
            boolean before = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
            boolean after = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (before && after) {
                return at;
            }
            from = at + 1;
        }
    }

    private static String cut(String text) {
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
    }
}
