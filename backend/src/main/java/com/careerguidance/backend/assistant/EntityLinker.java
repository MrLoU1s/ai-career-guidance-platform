package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the careers, skills, qualification levels and places ("the second one") a message mentions (design record, item
 * U2). Plain text matching on normalised words: lower case, punctuation gone, a plural reduced to its singular, and a
 * name matched as a run of whole words, so "actuaries" finds Actuary and "nursing" finds Nurse but "nurses'" does not
 * need a rule of its own.
 *
 * <p>Matching a name by embedding as a second stage was left out: a whole message's vector is a poor stand-in for the
 * career in it (the intent work measured that embeddings tell topic from intent poorly), so a miss costs a clarifying
 * question or the focus career, and a false hit would silently change the subject. The aliases file is how it grows.
 */
public class EntityLinker {

    /** One career the linker can recognise: its id, its title and the other names for it. */
    public record Career(String id, String title, List<String> aliases) {
    }

    private static final Pattern LEVEL = Pattern.compile("\\b(?:knqf\\s*)?level\\s*(\\d{1,2})\\b|\\bknqf\\s*(\\d{1,2})\\b");

    /**
     * "the second one", "third career", "the last": a place word, with "the" before it or a noun after it. A bare
     * "first" ("my first CV") or "the last" ("the last time") is not a place, so a bare place word counts only when
     * the message ends, or goes on with punctuation or a word like "to" or "please" (see {@link #closesAPlace}).
     */
    private static final Pattern PLACE = Pattern.compile(
            "\\b(the\\s+)?(first|second|third|fourth|fifth|1st|2nd|3rd|4th|5th|last)"
                    + "(?:\\s+(one|career|option|result|recommendation|job|choice)\\b)?");
    private static final Pattern FIRST_N = Pattern.compile("\\bfirst\\s+(two|three|2|3)\\b");
    private static final Pattern BOTH = Pattern.compile("\\b(?:both|the two|two of them)\\b");
    private static final Pattern NUMBERED = Pattern.compile("\\b(?:number|option|no\\.?|#)\\s*([1-9])\\b");

    private static final Map<String, Integer> PLACES = Map.ofEntries(Map.entry("first", 0), Map.entry("1st", 0),
            Map.entry("second", 1), Map.entry("2nd", 1), Map.entry("third", 2), Map.entry("3rd", 2),
            Map.entry("fourth", 3), Map.entry("4th", 3), Map.entry("fifth", 4), Map.entry("5th", 4));

    private final List<Career> careers;
    private final List<String> skills;

    public EntityLinker(List<Career> careers, List<String> skills) {
        this.careers = List.copyOf(careers);
        this.skills = List.copyOf(skills);
    }

    /**
     * @param message the student's message
     * @param listed the careers the assistant last listed, in the order it listed them (from the conversation state)
     */
    /** The skills careers require, as the dataset names them: the vocabulary a student's own words are matched to (item G1). */
    public List<String> skills() {
        return skills;
    }

    public Entities link(String message, List<String> listed) {
        List<String> words = words(message);
        return new Entities(careersNamed(words), careersByPlace(message.toLowerCase(Locale.ROOT), listed),
                skillsNamed(words), levels(message.toLowerCase(Locale.ROOT)));
    }

    private List<String> careersNamed(List<String> words) {
        // position of the first mention, so the careers come back in the order the student named them
        Map<Integer, String> byPosition = new java.util.TreeMap<>();
        for (Career career : careers) {
            int best = -1;
            List<String> names = new ArrayList<>(career.aliases());
            names.add(career.title());
            for (String name : names) {
                int at = indexOfRun(words, words(name));
                if (at >= 0 && (best < 0 || at < best)) {
                    best = at;
                }
            }
            if (best >= 0) {
                byPosition.putIfAbsent(best, career.id());
            }
        }
        return List.copyOf(byPosition.values());
    }

    private List<String> careersByPlace(String lower, List<String> listed) {
        if (listed.isEmpty()) {
            return List.of();
        }
        Map<Integer, String> byPosition = new LinkedHashMap<>();
        Matcher firstN = FIRST_N.matcher(lower);
        if (firstN.find()) {
            int n = firstN.group(1).equals("two") || firstN.group(1).equals("2") ? 2 : 3;
            for (int i = 0; i < Math.min(n, listed.size()); i++) {
                byPosition.put(i, listed.get(i));
            }
            return List.copyOf(byPosition.values());
        }
        if (BOTH.matcher(lower).find() && listed.size() >= 2) {
            return List.of(listed.get(0), listed.get(1));
        }
        Matcher place = PLACE.matcher(lower);
        while (place.find()) {
            boolean withNoun = place.group(3) != null;
            if (!withNoun && !(place.group(1) != null && closesAPlace(lower.substring(place.end())))) {
                continue;
            }
            String word = place.group(2);
            int index = word.equals("last") ? listed.size() - 1 : PLACES.get(word);
            if (index >= 0 && index < listed.size()) {
                byPosition.putIfAbsent(index, listed.get(index));
            }
        }
        Matcher numbered = NUMBERED.matcher(lower);
        while (numbered.find()) {
            int index = Integer.parseInt(numbered.group(1)) - 1;
            if (index < listed.size()) {
                byPosition.putIfAbsent(index, listed.get(index));
            }
        }
        return List.copyOf(byPosition.values());
    }

    private static boolean closesAPlace(String rest) {
        return rest.isBlank() || rest.matches("(?s)\\s*[?.!,;].*|\\s+(to|and|or|please|again)\\b.*");
    }

    private List<String> skillsNamed(List<String> words) {
        List<String> found = new ArrayList<>();
        for (String skill : skills) {
            if (indexOfRun(words, words(skill)) >= 0) {
                found.add(skill);
            }
        }
        return found;
    }

    private static List<Integer> levels(String lower) {
        List<Integer> found = new ArrayList<>();
        Matcher m = LEVEL.matcher(lower);
        while (m.find()) {
            int level = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
            if (level >= 1 && level <= 10 && !found.contains(level)) {
                found.add(level);
            }
        }
        return found;
    }

    /** Lower case, letters and digits only, each word reduced to a singular. */
    static List<String> words(String text) {
        String cleaned = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
        if (cleaned.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> words = new ArrayList<>();
        for (String word : cleaned.split(" ")) {
            words.add(singular(word));
        }
        return words;
    }

    static String singular(String word) {
        if (word.length() > 4 && word.endsWith("ies")) {
            return word.substring(0, word.length() - 3) + "y";
        }
        if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us")) {
            return word.substring(0, word.length() - 1);
        }
        return word;
    }

    /** Where the run of words first occurs whole inside the text's words; -1 for none. */
    private static int indexOfRun(List<String> text, List<String> run) {
        if (run.isEmpty() || run.size() > text.size()) {
            return -1;
        }
        for (int i = 0; i + run.size() <= text.size(); i++) {
            if (text.subList(i, i + run.size()).equals(run)) {
                return i;
            }
        }
        return -1;
    }
}
