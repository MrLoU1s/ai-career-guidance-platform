package com.careerguidance.backend.recommendation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The factual route note on a result (FR-04; Decision 46(d); specification Part 4 point 6). Everything it says comes
 * from {@code curation-rules.json}: the two preferences with their labels, the note template, the rule that splits
 * a route into sentences, and the pattern each route flag was derived with. The note is built from a ranking that
 * already exists and never changes it.
 *
 * <p>A career carries one note per preference the student has ticked whose flag is true for that career. The note
 * quotes the first sentence of the career's own {@code entry_routes} that the flag's pattern matches, in the
 * dataset's own cited words, so it states a fact beside the student's own stated preference and is not a fit label.
 * A false flag produces no note and implies nothing.
 */
public final class RouteNotes {

    private static final Logger log = LoggerFactory.getLogger(RouteNotes.class);

    static final String RULES_FILE = "curation-rules.json";

    /** One tickable preference: its stored id, the career flag it is checked against, and the words the student saw. */
    public record Preference(String id, String flag, String label) {
    }

    private final List<Preference> preferences;
    private final String template;
    private final Pattern sentenceSplit;
    private final Map<String, Pattern> evidence;

    RouteNotes(List<Preference> preferences, String template, Pattern sentenceSplit, Map<String, Pattern> evidence) {
        this.preferences = List.copyOf(preferences);
        this.template = template;
        this.sentenceSplit = sentenceSplit;
        this.evidence = Map.copyOf(evidence);
    }

    /** Python's regular expressions are Unicode-aware by default; so are these, as the validators' are. */
    private static Pattern compile(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS);
    }

    public static RouteNotes load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(RULES_FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        JsonNode rules = root.required("recommender").required("route_preferences");
        JsonNode flags = root.required("careers").required("route_flags");

        Map<String, Pattern> evidence = new LinkedHashMap<>();
        flags.properties().forEach(e -> {
            if (e.getValue().isObject() && e.getValue().has("evidence")) {
                evidence.put(e.getKey(), compile(e.getValue().get("evidence").asString()));
            }
        });
        List<Preference> preferences = new ArrayList<>();
        for (JsonNode p : rules.required("preferences")) {
            Preference preference = new Preference(p.required("id").asString(), p.required("flag").asString(),
                    p.required("label").asString());
            if (!evidence.containsKey(preference.flag())) {
                throw new IllegalStateException(RULES_FILE + ": preference " + preference.id() + " names the flag "
                        + preference.flag() + ", which careers.route_flags does not define");
            }
            preferences.add(preference);
        }
        String template = rules.required("note_template").asString();
        if (!template.contains("{label}") || !template.contains("{sentence}")) {
            throw new IllegalStateException(RULES_FILE + ": recommender.route_preferences.note_template must hold "
                    + "{label} and {sentence}");
        }
        return new RouteNotes(preferences, template, compile(rules.required("sentence_split").asString()), evidence);
    }

    /** The preferences in the rule file's order, which is also the order a student's ticks are stored in. */
    public List<Preference> preferences() {
        return preferences;
    }

    /**
     * The notes for one career, in the rule file's preference order.
     *
     * @param ticked the preference ids the student has ticked
     * @param flags the career's route flags by name ({@code route_internship}, {@code route_exam})
     * @param entryRoutes the career's recorded route, from which the sentence is quoted
     */
    public List<String> notesFor(List<String> ticked, Map<String, Boolean> flags, String entryRoutes) {
        List<String> notes = new ArrayList<>();
        for (Preference preference : preferences) {
            if (!ticked.contains(preference.id()) || !Boolean.TRUE.equals(flags.get(preference.flag()))) {
                continue;
            }
            String sentence = firstSentenceMatching(entryRoutes, evidence.get(preference.flag()));
            if (sentence == null) {
                // The import enforces that a true flag matches its route, so this cannot happen on loaded data. If it
                // ever did, no note is better than one that quotes nothing; the career is not named in the log.
                log.warn("A true {} flag matched no sentence of its route; no note was made", preference.flag());
                continue;
            }
            notes.add(template.replace("{label}", preference.label()).replace("{sentence}", sentence));
        }
        return notes;
    }

    /**
     * One kept constraint: the student's own words, and the limits the model read them as stating (rule ids; Decision 102(c), N-3).
     */
    public record Said(String words, List<String> limits) {
    }

    /**
     * Decision 94 option 5, as Decision 102(c), N-3 changed it: the notes a student's kept constraints add to one career. A constraint
     * the model read as stating a rule's limit (a field, never a pattern matched on the student's words) is checked against the career's
     * route; the first route sentence the rule's {@code route} matches is quoted, in the same template as a ticked preference's note,
     * with the student's own kept words as the label. Like every note, it states a fact beside what the student said and never changes
     * the list. One note per constraint at most, in the order kept.
     */
    public List<String> constraintNotes(List<Said> constraints, List<RankingV2Rules.ConstraintRule> rules, String entryRoutes) {
        List<String> notes = new ArrayList<>();
        if (entryRoutes == null || entryRoutes.isBlank()) {
            return notes;
        }
        for (Said said : constraints) {
            for (RankingV2Rules.ConstraintRule rule : rules) {
                if (!said.limits().contains(rule.id())) {
                    continue;
                }
                String sentence = firstSentenceMatching(entryRoutes, rule.route());
                if (sentence != null) {
                    String label = said.words().strip().replaceAll("[.!?]+$", "");
                    notes.add(template.replace("{label}", label).replace("{sentence}", sentence));
                    break;
                }
            }
        }
        return notes;
    }

    /** How a route is split into sentences ({@code recommender.route_preferences.sentence_split}). */
    Pattern sentenceSplit() {
        return sentenceSplit;
    }

    private String firstSentenceMatching(String entryRoutes, Pattern pattern) {
        for (String sentence : sentenceSplit.split(entryRoutes)) {
            String stripped = sentence.strip();
            if (pattern.matcher(stripped).find()) {
                return stripped;
            }
        }
        return null;
    }
}
