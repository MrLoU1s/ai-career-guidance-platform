package com.careerguidance.backend.cvcoaching;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the platform checks in code before a student sees any part of a coaching run (v2 plan 6.11; Decisions 97 and 98). The model
 * proposes; these decide:
 * <ul>
 * <li>a quote is shown only if it is in the text it claims to come from: a requirement must quote the job description (C1), and
 * evidence must quote the CV (C2);</li>
 * <li>a rewrite of the student's line is refused if it adds a fact the line does not hold: a number, a name, a tool or an
 * organisation (C5). "[add the number]" and the other bracketed placeholders are the student's to fill and are not facts;</li>
 * <li>no part may score the CV, rate it, or speak of hiring, pay, demand or anyone's chances (FR-05's non-outputs, kept).</li>
 * </ul>
 * The same wording and quotation tests guard the conversation about a coaching run (item G4) and interview practice's guidance.
 */
public final class CoachingChecks {

    private CoachingChecks() {
    }

    /** Text in quotation marks: straight or curly double quotes. */
    private static final Pattern QUOTED = Pattern.compile("[\"“”]([^\"“”]+)[\"“”]");

    /**
     * A score, rating or claim about hiring, pay or demand (FR-05 Not output; G-b point 5). Not applied to the student's own
     * lines ("scored 450 marks" is theirs to write). "Grade" is not on the list: "add your KCSE grade" is ordinary CV advice in Kenya.
     */
    private static final List<String> BANNED_PARTS = List.of(
            "\\b\\d+(\\.\\d+)?\\s*/\\s*(5|10|100)\\b", "\\bout of (5|10|100|five|ten|a hundred)\\b",
            "\\bscor(e|es|ed|ing)\\b", "\\brat(ing|ings|ed)\\b", "\\bATS\\b", "applicant[- ]tracking",
            "\\bhir(e|ed|ing|eable|able)\\b", "\\bemployab(le|ility)\\b", "\\bchances?\\b", "\\blikely to (get|be)\\b",
            "\\bguarantee", "\\bsalar(y|ies)\\b", "\\bpay\\b(?!\\s+(close\\s+)?attention)", "\\bdemand for\\b",
            "\\bmatch(es|ed|ing)? (score|rate|percentage)\\b", "\\breadiness\\b");
    private static final Pattern BANNED = Pattern.compile("%|" + String.join("|", BANNED_PARTS), Pattern.CASE_INSENSITIVE);

    /**
     * The same, without the percentage sign, for a line written as the student's own (a CV line, a rewrite of one, a stronger
     * interview answer): since Decision 100(e) those lines carry realistic figures, and "cut errors by 40%" is an achievement, not
     * a match percentage. Scores, ratings out of ten, hiring, pay and readiness stay banned in them (Decision 106).
     */
    private static final Pattern BANNED_IN_OWN_LINES = Pattern.compile(String.join("|", BANNED_PARTS), Pattern.CASE_INSENSITIVE);

    /** Wording a line written as the student's own may not use (see {@link #BANNED_IN_OWN_LINES}). */
    public static boolean usesBannedOwnLineWording(String text) {
        return text != null && BANNED_IN_OWN_LINES.matcher(text.toLowerCase(Locale.ROOT)).find();
    }

    /** A placeholder the student fills in: "[add the number]", "[name of the school]". Never a fact. */
    static final Pattern PLACEHOLDER = Pattern.compile("\\[[^\\]\\n]{1,60}\\]");

    /** A number as a fact: digits, with any thousands marks, decimal point or percentage sign. */
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,.]*%?");

    /** A word that names something: it starts with a capital, or is an acronym, or carries a digit or a sign (C#, Node.js). */
    private static final Pattern NAME = Pattern.compile("[A-Z][\\p{L}\\p{N}&+#.'-]*|[\\p{L}]+[#+]+|[\\p{L}]+\\.[\\p{L}]+");

    /** Capitalised words that name nothing in a CV line: they open sentences or are ordinary words written with a capital. */
    private static final Set<String> NOT_NAMES = Set.of("i", "a", "an", "the", "and", "or", "of", "in", "on", "at", "to", "for",
            "with", "by", "from", "as", "my", "our", "we", "this", "that", "these", "those", "using", "used", "through", "across",
            "including", "during", "while", "over", "under", "into", "within", "per", "each", "every", "both", "all");

    /** A list item is at most this many words (Decision 59(b), measured on the four made-up CVs in scripts/fixtures/cv). */
    static final int MAX_PIECE_WORDS = 5;

    private static final Pattern SEPARATOR = Pattern.compile("(?<!\\d),|,(?!\\d{3}(?!\\d))|[;|•·]");
    private static final Pattern LEADING_BULLET = Pattern.compile("^[\\s•·\\-–—*▪●○◦]+");
    private static final Pattern LEADING_LABEL = Pattern.compile("^[^:,;|•·]{1,40}:\\s+");

    /** All whitespace, line breaks included, reduced to single spaces: how a quote is compared with its source. */
    static String flat(String text) {
        return text == null ? "" : text.replace(' ', ' ').replaceAll("[\\s\\p{Z}]+", " ").strip();
    }

    /** As {@link #flat}, lower case, with curly quotes and long dashes made plain: the form two texts are compared in. */
    public static String comparable(String text) {
        return flat(text).toLowerCase(Locale.ROOT).replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
                .replace('–', '-').replace('—', '-');
    }

    /**
     * Whether {@code quote} is in {@code source}, as the student or the employer wrote it (C1, C2). A quote of fewer than two
     * words or eight characters proves nothing and is refused; a bullet mark at its start is not part of it.
     */
    public static boolean quotes(String quote, String source) {
        String q = comparable(LEADING_BULLET.matcher(quote == null ? "" : quote).replaceFirst(""));
        if (q.length() < 8 || q.split(" ").length < 2) {
            return false;
        }
        return comparable(source).contains(q);
    }

    /** The CV line (or job description line) a verified quote comes from, as written there; null when it is not there. */
    static String lineOf(String quote, String source) {
        String q = comparable(LEADING_BULLET.matcher(quote == null ? "" : quote).replaceFirst(""));
        for (String line : source.split("\n")) {
            if (comparable(line).contains(q)) {
                return line.strip();
            }
        }
        return null;
    }

    /**
     * The facts of one line (C5): its numbers, the words that name something, and the vocabulary's terms (a tool or a knowledge
     * area written in small letters is still a fact). Placeholders are taken out first. Compared in lower case.
     */
    static Set<String> factsOf(String line, CoachingVocabulary vocabulary) {
        String text = PLACEHOLDER.matcher(line == null ? "" : line).replaceAll(" ");
        Set<String> facts = new LinkedHashSet<>();
        Matcher number = NUMBER.matcher(text);
        while (number.find()) {
            facts.add(number.group().replaceAll("[,.]+$", "").replace(",", ""));
        }
        for (String sentence : text.split("(?<=[.!?;:])\\s+|\\n")) {
            String[] words = flat(sentence).split(" ");
            for (int i = 0; i < words.length; i++) {
                String word = words[i].replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}#+]+$", "");
                if (word.isEmpty() || NOT_NAMES.contains(word.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                boolean opens = i == 0;
                boolean named = NAME.matcher(word).matches() && (!opens || word.equals(word.toUpperCase(Locale.ROOT))
                        && word.length() > 1 || word.matches(".*[\\d#+.].*"));
                if (named) {
                    facts.add(word.toLowerCase(Locale.ROOT));
                }
            }
        }
        if (vocabulary != null) {
            facts.addAll(vocabulary.termsIn(text));
        }
        return facts;
    }

    /**
     * The facts {@code rewrite} holds that {@code original} does not (C5): a number, a name, a tool or an organisation the student
     * never wrote. Empty means the rewrite may be shown. A fact counts as present when the original holds it anywhere, in any case.
     */
    public static List<String> addedFacts(String original, String rewrite, CoachingVocabulary vocabulary) {
        String source = comparable(original);
        String sourceDigits = source.replace(",", "");
        // A term the original already names, written another way ("Microsoft Excel" for "excel"), adds nothing: its words are excused.
        java.util.Set<String> excused = new java.util.HashSet<>();
        if (vocabulary != null) {
            for (String term : vocabulary.termsIn(rewrite)) {
                if (vocabulary.names(original, term)) {
                    vocabulary.aliasesOf(term).forEach(alias -> excused.addAll(List.of(alias.split("[\\s.]+"))));
                }
            }
        }
        List<String> added = new ArrayList<>();
        for (String fact : factsOf(rewrite, vocabulary)) {
            String f = comparable(fact);
            boolean present = f.matches("[\\d.%]+") ? sourceDigits.contains(f) : containsWord(source, f) || excused.contains(f)
                    || vocabulary != null && vocabulary.aliasesOf(f).stream().anyMatch(alias -> containsWord(source, alias));
            if (!present) {
                added.add(fact);
            }
        }
        return added;
    }

    private static boolean containsWord(String text, String word) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }

    /**
     * Whether a reply in a conversation about a coaching run writes the student's CV for them (item G4): four or more words in
     * quotation marks the CV does not contain, or the wording coaching may not use.
     */
    public static boolean writesTheCv(String reply, String cvText) {
        return putsNewWordsInQuotes(reply, cvText) || usesBannedWording(reply);
    }

    /**
     * Four or more words in quotation marks that {@code text} does not contain: the reply is putting words of its own in the
     * student's mouth. In a conversation about coaching the text is the CV (item G4); in a practice interview it is the student's
     * answer (item G3, Decision 69(c)).
     */
    public static boolean putsNewWordsInQuotes(String reply, String text) {
        String flatText = flat(text);
        Matcher quoted = QUOTED.matcher(reply == null ? "" : reply);
        while (quoted.find()) {
            String inner = flat(quoted.group(1));
            if (inner.split(" ").length >= 4 && !flatText.contains(inner)) {
                return true;
            }
        }
        return false;
    }

    /** The wording coaching may not use: a score, a rating, a hiring, pay or demand claim, readiness (FR-05 Not output). */
    public static boolean usesBannedWording(String text) {
        return text != null && BANNED.matcher(text.toLowerCase(Locale.ROOT)).find();
    }

    /**
     * A line that is a list of skills or tools, or one item of such a line, is a claim and not evidence of a skill in use (G-b
     * point 4): evidence that only lists a requirement shows it partly, never fully. A list is three or more short pieces.
     */
    static boolean isListOrListItem(String quote, String cvText) {
        if (isList(quote)) {
            return true;
        }
        String q = comparable(LEADING_BULLET.matcher(quote).replaceFirst(""));
        for (String line : cvText.split("\n")) {
            if (comparable(line).contains(q) && isList(line)) {
                return true;
            }
        }
        return false;
    }

    static boolean isList(String text) {
        String body = LEADING_LABEL.matcher(LEADING_BULLET.matcher(flat(text)).replaceFirst("")).replaceFirst("");
        List<String> pieces = new ArrayList<>();
        for (String piece : SEPARATOR.split(body)) {
            if (!flat(piece).isEmpty()) {
                pieces.add(flat(piece));
            }
        }
        return pieces.size() >= 3 && pieces.stream().allMatch(p -> p.split(" ").length <= MAX_PIECE_WORDS);
    }
}
