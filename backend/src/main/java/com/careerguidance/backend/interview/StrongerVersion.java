package com.careerguidance.backend.interview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.careerguidance.backend.cvcoaching.CoachingChecks;

/**
 * <b>Version 2, Sprint 7A (Decision 100(e)):</b> a stronger version is never refused for adding knowledge, a number or a name. What the
 * check below found the rewrite adding is no longer a refusal but {@link #beyond}: the version is shown under {@link #HEADING_BEYOND}
 * with {@link #NOTICE}. It is still refused for quotation marks, a long or unclosed bracket, a length beyond the ceiling, and wording
 * the guidance may not use.
 *
 * <p>"Show me a stronger version" in interview practice (Decision 81(e); Decision 83(e) and (g)(8)): on request, one model call rewrites the
 * student's own answer, using only what it says, arranged by the method of the question it answered, with any part the answer left out
 * put as a short instruction in square brackets. The words of the request and of the heading and failure sentence are Decision 83(g)(8)'s,
 * and the check is its rule. Writing a model answer from nothing stays forbidden (FR-06), as do scores and readiness ratings.
 *
 * <p>The check is lexical, and its limit is stated in the decision: a fact invented in lower case ("led a team") passes it. It refuses
 * what it can see without a model: a number the answer does not contain, a capitalised word (a name, a place, an organisation) that is
 * in neither the answer, the question nor the career's title, quotation marks, a bracketed instruction of more than fifteen words, a
 * rewrite much longer than asked, and the wording the guidance may not use.
 *
 * <p>Decision 87 amended the numbers after a full-length answer was refused: the ceiling follows the answer, the bracket limit is
 * fifteen words, the token cap is 360, and the rewrite is not streamed (the check runs on the finished text, so a draft would be shown
 * and then withdrawn).
 *
 * <p>Version 2 (Decision 99; M-31) relaxes the ceiling to the answer's length plus 60 words, up to 600, since the hosted model writes
 * at length in seconds, and adds CV coaching's no-new-facts check beside this one ({@link InterviewCoach#stronger}). The request is
 * now {@link InterviewCoach#STRONGER_RULES}; the heading, the failure sentence and the check are kept.
 */
final class StrongerVersion {

    /** The button, and the student's message it stands for (Decision 83(e): the server stores its own fixed words). */
    static final String BUTTON = "Show me a stronger version";

    /** Decision 83(g)(8): the heading the reply is stored under. */
    static final String HEADING = "A stronger version of your answer, using only what you said:";

    /** The heading of a version that adds what the answer did not say (Decision 100(e)). */
    static final String HEADING_BEYOND = "A stronger version of your answer:";

    /** Shown under a version that goes beyond the answer (Decision 100(e)): the student must understand what it adds. */
    static final String NOTICE = "This version adds things your answer did not say. Make sure you understand everything in it, and "
            + "could explain it in an interview, before you use it.";

    /**
     * Decision 83(g)(8): the reply when the check fails. Decision 87(d)'s last sentence ("whatever you type next is taken as your
     * answer") is dropped: the stronger version is now a button on an answer, and the box always answers the question shown.
     */
    static final String FAILED = "I couldn't write a stronger version this time. The feedback above shows which parts to add next time.";

    /** An answer shorter than this many words gets no button: there is too little in it to rearrange (Decision 83(e)). */
    static final int MIN_ANSWER_WORDS = 20;

    /** The most words the rewrite is asked to have is the answer's own length plus {@link #ROOM}, up to this many (M-31). */
    private static final int MOST_WORDS = 600;
    private static final int ROOM = 60;
    /** The check allows this many words more than the request asked for (Decision 83(g)(8)). */
    private static final int SLACK = 20;
    /** A bracketed instruction is at most this many words (Decision 87(b), raised from ten). */
    private static final int MOST_BRACKET_WORDS = 15;

    private static final Pattern READINESS = Pattern.compile("\\b(ready|readiness)\\b|pass the interview", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET = Pattern.compile("\\[([^\\[\\]]*)\\]");
    private static final Pattern DIGITS = Pattern.compile("\\d+(?:[.,]\\d+)*");
    private static final Pattern WORD = Pattern.compile("\\p{L}[\\p{L}\\p{M}'’-]*");

    private static final Map<String, Integer> UNITS = new HashMap<>();
    private static final Map<String, Integer> TENS = new HashMap<>();
    private static final Map<String, Integer> BIG = new HashMap<>();

    static {
        String[] units = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
                "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < units.length; i++) {
            UNITS.put(units[i], i);
        }
        String[] tens = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        for (int i = 0; i < tens.length; i++) {
            TENS.put(tens[i], 20 + 10 * i);
        }
        BIG.put("hundred", 100);
        BIG.put("thousand", 1000);
        BIG.put("million", 1_000_000);
    }

    private StrongerVersion() {
    }

    // ---- who may be offered one, and the request ---------------------------------------------------------------------------

    static int wordCount(String text) {
        String stripped = text == null ? "" : text.strip();
        return stripped.isEmpty() ? 0 : stripped.split("\\s+").length;
    }

    /** Whether an answer is long enough to be offered a stronger version: 20 words or more. */
    static boolean eligible(String answer) {
        return answer != null && wordCount(answer) >= MIN_ANSWER_WORDS;
    }

    /** The most words the rewrite is asked to have: the answer's own length plus 60, up to 600 (M-31). */
    static int wordsAsked(String answer) {
        return Math.min(MOST_WORDS, wordCount(answer) + ROOM);
    }

    // ---- the check ---------------------------------------------------------------------------------------------------------

    /**
     * Whether a rewrite may be shown (Decision 83(g)(8)). Empty when it passes; otherwise the first rule it breaks, in words, for the
     * audit and for the tests (the student is told only {@link #FAILED}).
     *
     * @param answer the student's answer, and {@code question} the question it answered
     * @param title the career's title
     * @param w the number of words the request asked for
     */
    static Optional<String> problem(String text, String answer, String question, String title, int w) {
        String quoted = text.replaceAll("[^\"“”]", "");
        if (!quoted.isEmpty()) {
            return Optional.of("it has quotation marks");
        }
        Matcher brackets = BRACKET.matcher(text);
        while (brackets.find()) {
            if (wordCount(brackets.group(1)) > MOST_BRACKET_WORDS) {
                return Optional.of("a bracketed instruction is longer than " + MOST_BRACKET_WORDS + " words");
            }
        }
        String outside = BRACKET.matcher(text).replaceAll(" ");
        if (outside.contains("[") || outside.contains("]")) {
            return Optional.of("a square bracket is not closed or opened");
        }
        if (wordCount(text) > w + SLACK) {
            return Optional.of("it is longer than " + (w + SLACK) + " words");
        }
        if (CoachingChecks.usesBannedOwnLineWording(text) || READINESS.matcher(text).find()) {
            return Optional.of("it uses wording the guidance may not use");
        }
        return Optional.empty();
    }

    /**
     * What a rewrite adds that the answer, the question and the career do not hold: a number, or a capitalised word mid-sentence (a
     * name, a place, an organisation, a tool). Empty when it adds none. Since Decision 100(e) this is a notice, never a refusal.
     */
    static Optional<String> beyond(String text, String answer, String question, String title) {
        String outside = BRACKET.matcher(text).replaceAll(" ");
        Set<Long> inAnswer = numbersIn(answer);
        for (long number : numbersIn(outside)) {
            if (!inAnswer.contains(number)) {
                return Optional.of("it has the number " + number + ", which the answer does not");
            }
        }
        Set<String> known = wordsOf(answer + " " + (question == null ? "" : question) + " " + (title == null ? "" : title));
        for (String word : capitalisedMidSentence(outside)) {
            String lower = word.toLowerCase(Locale.ROOT);
            String bare = lower.replaceAll("['’]s$", "");
            if (!known.contains(lower) && !known.contains(bare)) {
                return Optional.of("it has the name " + word + ", which the answer, the question and the career do not");
            }
        }
        return Optional.empty();
    }

    /** Every number in a text, in digits or in words, as its value; "twenty-five" and "25" are the same number. */
    static Set<Long> numbersIn(String text) {
        Set<Long> found = new HashSet<>();
        Matcher digits = DIGITS.matcher(text);
        while (digits.find()) {
            try {
                found.add(Long.parseLong(digits.group().replaceAll("[.,]", "")));
            } catch (NumberFormatException e) {
                found.add((long) digits.group().hashCode());
            }
        }
        List<String> words = new ArrayList<>();
        Matcher word = WORD.matcher(text.replace('-', ' '));
        while (word.find()) {
            words.add(word.group().toLowerCase(Locale.ROOT));
        }
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            if (TENS.containsKey(w)) {
                int value = TENS.get(w);
                if (i + 1 < words.size() && UNITS.containsKey(words.get(i + 1)) && UNITS.get(words.get(i + 1)) >= 1
                        && UNITS.get(words.get(i + 1)) <= 9) {
                    value += UNITS.get(words.get(i + 1));
                    i++;
                }
                found.add((long) value);
            } else if (UNITS.containsKey(w)) {
                found.add((long) UNITS.get(w));
            } else if (BIG.containsKey(w)) {
                found.add((long) BIG.get(w));
            }
        }
        return found;
    }

    /** The words of a text, lower-cased, apostrophes kept: the vocabulary a rewrite may draw its names from. */
    private static Set<String> wordsOf(String text) {
        Set<String> words = new HashSet<>();
        Matcher word = WORD.matcher(text);
        while (word.find()) {
            String lower = word.group().toLowerCase(Locale.ROOT);
            words.add(lower);
            words.add(lower.replaceAll("['’]s$", ""));
        }
        return words;
    }

    /**
     * The capitalised words that do not begin a sentence, other than "I" (and "I'm", "I've" and the like): the start of the text, and
     * what follows a full stop, a question or exclamation mark, or a line break, begin a sentence.
     */
    private static List<String> capitalisedMidSentence(String text) {
        List<String> found = new ArrayList<>();
        Matcher word = WORD.matcher(text);
        while (word.find()) {
            String w = word.group();
            if (!Character.isUpperCase(w.codePointAt(0)) || isI(w)) {
                continue;
            }
            int before = word.start() - 1;
            boolean newLine = false;
            while (before >= 0 && (Character.isWhitespace(text.charAt(before)) || text.charAt(before) == '*' || text.charAt(before) == '-')) {
                newLine |= text.charAt(before) == '\n';
                before--;
            }
            boolean starts = before < 0 || newLine || ".!?".indexOf(text.charAt(before)) >= 0;
            if (!starts) {
                found.add(w);
            }
        }
        return found;
    }

    private static boolean isI(String word) {
        return word.equals("I") || word.startsWith("I'") || word.startsWith("I’");
    }
}
