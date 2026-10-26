package com.careerguidance.backend.conversation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.careerguidance.backend.conversation.GenerationClient.Generation;

/**
 * The "Validate response" step of Figure 4.4: a basic sanity check, not a groundedness classifier
 * (conformance-audit item #4; G-e point 6). The answer must be non-empty, well-formed text within the cap.
 * An answer the cap cut off is trimmed back to where it last ended cleanly (Decision 48(c)).
 *
 * <p>Passage markers are checked after the trimming (Decision 66(d)). The numbers a marker may use are those shown in the
 * prompt; {@code [n]}, {@code [n][m]} and {@code [n, m]} are read, an unknown number is removed, repeats within a run are
 * merged and the space left behind is tidied. An answer is never failed over its markers, missing or removed.
 */
public final class AnswerCheck {

    /**
     * @param text the answer to store and show, markers checked
     * @param cited the numbers its markers use, each once, in the order they first appear
     * @param removed how many markers named a number that was not shown, and were taken out
     */
    public record Checked(String text, List<Integer> cited, int removed) {
    }

    private static final String GROUP = "\\[\\s*\\d{1,6}(?:\\s*,\\s*\\d{1,6})*\\s*\\]";
    private static final Pattern RUN = Pattern.compile(GROUP + "(?:\\s*" + GROUP + ")*");
    private static final Pattern NUMBER = Pattern.compile("\\d{1,6}");

    private AnswerCheck() {
    }

    /** The answer to store and return, markers left as the model wrote them; throws if there is none. */
    public static String accept(Generation generation) {
        return sane(trimmed(generation));
    }

    /**
     * As {@link #accept}, with the markers checked against {@code known}, the numbers shown in the prompt (none, and every
     * marker goes, when citations are off).
     */
    public static Checked check(Generation generation, Set<Integer> known) {
        Checked checked = markers(trimmed(generation), known);
        return new Checked(sane(checked.text()), checked.cited(), checked.removed());
    }

    private static String trimmed(Generation generation) {
        String text = generation.content() == null ? "" : generation.content().strip();
        return generation.cutOffByCap() ? trimToLastCompleteEnd(text) : text;
    }

    private static String sane(String text) {
        if (text.isEmpty() || text.codePoints().noneMatch(Character::isLetter)) {
            throw new AnswerUnavailableException("the model's answer failed the sanity check");
        }
        return text;
    }

    /**
     * The markers of a text checked against {@code known}, without the sanity test. A flow that rebuilds an answer from parts
     * (item G3 joins the guidance to the question) uses it to read the markers of the text it finally stores.
     */
    public static Checked markers(String text, Set<Integer> known) {
        Matcher run = RUN.matcher(text);
        StringBuilder out = new StringBuilder();
        List<Integer> cited = new ArrayList<>();
        int removed = 0;
        int copied = 0;
        while (run.find()) {
            out.append(text, copied, run.start());
            copied = run.end();
            List<Integer> kept = new ArrayList<>();
            Matcher number = NUMBER.matcher(run.group());
            while (number.find()) {
                int n = Integer.parseInt(number.group());
                if (!known.contains(n)) {
                    removed++;
                } else if (!kept.contains(n)) {
                    kept.add(n);
                }
            }
            if (kept.isEmpty()) {
                // The marker is gone; so is the space that stood before it where nothing but punctuation or a space follows.
                char after = copied < text.length() ? text.charAt(copied) : '\n';
                if (Character.isWhitespace(after) || ".,;:!?)".indexOf(after) >= 0) {
                    int end = out.length();
                    while (end > 0 && (out.charAt(end - 1) == ' ' || out.charAt(end - 1) == '\t')) {
                        end--;
                    }
                    out.setLength(end);
                }
            } else {
                kept.forEach(n -> out.append('[').append(n).append(']'));
                kept.stream().filter(n -> !cited.contains(n)).forEach(cited::add);
            }
        }
        out.append(text, copied, text.length());
        return new Checked(out.toString().strip(), List.copyOf(cited), removed);
    }

    /**
     * Cuts a capped answer back to the later of its last sentence end ({@code . ! ?}, with any closing quote,
     * bracket or emphasis mark after it) and its last line break, so a half-written sentence or list item is
     * dropped. Nothing complete left means an empty string.
     */
    public static String trimToLastCompleteEnd(String text) {
        int end = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') {
                int j = i + 1;
                while (j < text.length() && "\"')]*_".indexOf(text.charAt(j)) >= 0) {
                    j++;
                }
                if (j == text.length() || Character.isWhitespace(text.charAt(j))) {
                    end = Math.max(end, j);
                }
            } else if (c == '\n') {
                end = Math.max(end, i);
            }
        }
        return end < 0 ? "" : text.substring(0, end).strip();
    }
}
