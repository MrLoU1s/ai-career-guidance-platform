package com.careerguidance.backend.cvreview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.careerguidance.backend.cvreview.CvFeedback.Checks;
import com.careerguidance.backend.cvreview.CvFeedback.SkillEvidence;
import com.careerguidance.backend.cvreview.CvFeedback.Stored;
import com.careerguidance.backend.cvreview.CvFeedback.Suggestion;
import com.careerguidance.backend.cvreview.CvFeedback.TargetCareer;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the application verifies in a reply before a student sees it (specification Part 4; Decision 58, R3). The
 * schema already fixes the reply's shape; a 4-billion-parameter model can still paraphrase while claiming to quote,
 * write a new line inside a "change", or name a score. A suggestion that fails a check is dropped, not repaired.
 *
 * <p>A verified quote proves the line is in the CV, not that it supports the suggestion: that is the groundedness
 * audit's question (NFR-03), not this class's.
 */
public final class CvReviewChecks {

    /** Text in quotation marks: straight or curly double quotes. */
    private static final Pattern QUOTED = Pattern.compile("[\"“”]([^\"“”]+)[\"“”]");

    /**
     * A score, rating or claim about hiring, pay or demand (FR-05 Not output; G-b point 5), in a section or a change. Not
     * applied to the quote, which is the student's own line ("scored 450 marks" is theirs to write). "Grade" is not on
     * the list: "add your KCSE grade" is ordinary CV advice in Kenya, and a mark given to the CV would use one of these.
     */
    private static final Pattern BANNED = Pattern.compile(String.join("|",
            "%", "\\b\\d+(\\.\\d+)?\\s*/\\s*(5|10|100)\\b", "\\bout of (5|10|100|five|ten|a hundred)\\b",
            "\\bscor(e|es|ed|ing)\\b", "\\brat(ing|ings|ed)\\b", "\\bATS\\b", "applicant[- ]tracking",
            "\\bhir(e|ed|ing|eable|able)\\b", "\\bemployab(le|ility)\\b", "\\bchances?\\b", "\\blikely to (get|be)\\b",
            "\\bguarantee", "\\bsalar(y|ies)\\b", "\\bpay\\b(?!\\s+(close\\s+)?attention)", "\\bdemand for\\b"),
            Pattern.CASE_INSENSITIVE);

    /**
     * What separates the items of a list: a comma, semicolon, bar or bullet mark. A comma between digits that open a
     * group of exactly three ("200,000") is a thousands mark, not a separator; "2020,2021" and "1,2" still split.
     */
    private static final Pattern SEPARATOR = Pattern.compile("(?<!\\d),|,(?!\\d{3}(?!\\d))|[;|•·]");

    /** A bullet mark (or dash) at the start of a line is not a separator, whatever character it is. */
    private static final Pattern LEADING_BULLET = Pattern.compile("^[\\s•·\\-–—*▪●○◦]+");

    /** "Backend:" in "Backend: Java 21, Spring Boot": a heading of the list, not one of its items. */
    private static final Pattern LEADING_LABEL = Pattern.compile("^[^:,;|•·]{1,40}:\\s+");

    /**
     * A list has three or more pieces and every piece is at most this many words (Decision 59(b)). Set from the four
     * made-up CVs in {@code scripts/fixtures/cv} on 2026-10-15: of their 43 lines with three or more pieces under the
     * old rule, every skills, tools, languages, units, interests, contact and education line has pieces of at most five
     * words (the longest, "ability to work under pressure", has five), and every line with a clause or sentence in it
     * has a piece of eight words or more (8 to 17). Four would have let that five-word piece through. Six or seven
     * would fit the data too, but each step up refuses more sentences made of short clauses, so the smallest value
     * the data allows is used. A sentence of three or more clauses of five words or fewer is still called a list.
     */
    static final int MAX_PIECE_WORDS = 5;

    /** A section label is one to four words and at most 40 characters, never a sentence (Decision 59(a)). */
    static final int MAX_LABEL_WORDS = 4;
    static final int MAX_LABEL_CHARS = 40;
    private static final Pattern SENTENCE_PUNCTUATION = Pattern.compile("[:;!?]|\\.(\\s|$)");

    private final JsonMapper json;
    private final int maxSuggestions;

    public CvReviewChecks(JsonMapper json, int maxSuggestions) {
        this.json = json;
        this.maxSuggestions = maxSuggestions;
    }

    /** The reply would not be a review: cut off, not the schema's shape, or nothing left in any panel. */
    static final class Rejected extends RuntimeException {
        Rejected(String why) {
            super(why);
        }
    }

    Stored apply(CvReviewModel.Reply reply, String cvText, TargetCareer career) {
        if (reply.cutOffByCap()) {
            throw new Rejected("the reply reached the output cap");
        }
        JsonNode root;
        try {
            root = json.readTree(reply.content() == null ? "" : reply.content());
        } catch (JacksonException e) {
            throw new Rejected("the reply is not JSON");
        }
        if (root == null || !root.isObject()) {
            throw new Rejected("the reply is not a JSON object");
        }
        String cv = flat(cvText);
        Counter count = new Counter();
        List<List<Suggestion>> panels = new ArrayList<>();
        for (String name : CvReviewPrompt.PANELS) {
            JsonNode panel = root.get(name);
            if (panel == null || !panel.isArray()) {
                throw new Rejected("the reply has no " + name + " panel");
            }
            panels.add(panel(panel, cv, count));
        }
        if (panels.stream().allMatch(List::isEmpty)) {
            throw new Rejected("no suggestion is left in any panel");
        }
        List<SkillEvidence> relevance = career == null ? null : relevance(root.get("relevance"), career, cvText, cv, count);
        return new Stored(panels.get(0), panels.get(1), panels.get(2), relevance,
                new Checks(count.produced, count.kept, count.quotesNotFound, count.rewrites, count.wording,
                        count.downgraded, count.labels));
    }

    private List<Suggestion> panel(JsonNode items, String cv, Counter count) {
        List<Suggestion> kept = new ArrayList<>();
        for (JsonNode item : items) {
            count.produced++;
            String section = text(item, "section");
            String quote = text(item, "quote");
            String change = text(item, "change");
            if (section.isEmpty() || change.isEmpty()) {
                continue;
            }
            if (!quote.isEmpty() && !cv.contains(flat(quote))) {
                count.quotesNotFound++;
                continue;
            }
            if (carriesRewrite(change, cv)) {
                count.rewrites++;
                continue;
            }
            if (BANNED.matcher(section).find() || BANNED.matcher(change).find()) {
                count.wording++;
                continue;
            }
            // Last, so the counters above keep counting what they always counted. Dropped, never tidied (Decision 59).
            if (!isShortLabel(section)) {
                count.labels++;
                continue;
            }
            if (kept.size() < maxSuggestions) {
                kept.add(new Suggestion(section, quote, change));
                count.kept++;
            }
        }
        return kept;
    }

    /**
     * Every required skill, in {@code career_records} order. "Shown" stands only with a quote that is in the CV and is
     * not a list of skills or one item of one: a skill named in a list is a claim, not evidence of the skill in use
     * (G-b point 4; measured 2026-10-10, when "Python" alone was offered as evidence of Programming).
     */
    private List<SkillEvidence> relevance(JsonNode node, TargetCareer career, String cvText, String cv, Counter count) {
        List<SkillEvidence> out = new ArrayList<>();
        for (String skill : career.requiredSkills()) {
            JsonNode entry = node == null ? null : node.get(skill);
            boolean claimed = entry != null && entry.path("shown").asBoolean(false);
            String quote = entry == null ? "" : text(entry, "quote");
            boolean stands = claimed && !quote.isEmpty() && cv.contains(flat(quote)) && !isListOrListItem(quote, cvText);
            if (claimed && !stands) {
                count.downgraded++;
            }
            out.add(new SkillEvidence(skill, stands, stands ? quote : ""));
        }
        return out;
    }

    /**
     * Whether a reply in a conversation about a review writes the student's CV for them (item G4): four or more words in
     * quotation marks that the CV does not contain, or the wording a review may not use (a score, a rating, a hiring chance).
     * The same two tests the review's own suggestions pass.
     */
    public static boolean writesTheCv(String reply, String cvText) {
        return putsNewWordsInQuotes(reply, cvText) || usesBannedWording(reply);
    }

    /**
     * Four or more words in quotation marks that {@code text} does not contain: the reply is putting words of its own in the
     * student's mouth. In a conversation about a review the text is the CV (item G4); in a practice interview it is the
     * student's answer (item G3, Decision 69(c)).
     */
    public static boolean putsNewWordsInQuotes(String reply, String text) {
        return carriesRewrite(reply, flat(text));
    }

    /** The wording a review may not use: a score, a rating, a hiring, pay or demand claim (FR-05 Not output). */
    public static boolean usesBannedWording(String reply) {
        return banned(reply);
    }

    /** A change that puts four or more words in quotation marks that the CV does not contain is writing the CV. */
    static boolean carriesRewrite(String change, String flatCv) {
        Matcher quoted = QUOTED.matcher(change);
        while (quoted.find()) {
            String inner = flat(quoted.group(1));
            if (inner.split(" ").length >= 4 && !flatCv.contains(inner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A quote that is a list of skills or tools, or one item of such a line of the CV, is a claim and not evidence of
     * a skill in use (G-b point 4). A list is three or more pieces that are each short (Decision 59(b)); a sentence
     * with commas in it has a long piece and is not one (conformance row 53).
     */
    static boolean isListOrListItem(String quote, String cvText) {
        if (isList(quote)) {
            return true;
        }
        String flatQuote = flat(quote);
        String bareQuote = flat(LEADING_BULLET.matcher(quote).replaceFirst(""));
        for (String line : cvText.split("\n")) {
            if (flat(line).contains(flatQuote) && isList(line)) {
                for (boolean withoutLabel : new boolean[] {true, false}) {
                    for (String item : pieces(line, withoutLabel)) {
                        if (item.equals(flatQuote) || item.equals(bareQuote)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    static boolean isList(String text) {
        List<String> pieces = pieces(text, true);
        return pieces.size() >= 3 && pieces.stream().allMatch(p -> words(p) <= MAX_PIECE_WORDS);
    }

    /** The non-empty pieces of a line, split at the separators, after a leading bullet (and, optionally, label). */
    private static List<String> pieces(String line, boolean withoutLabel) {
        String body = LEADING_BULLET.matcher(flat(line)).replaceFirst("");
        if (withoutLabel) {
            body = LEADING_LABEL.matcher(body).replaceFirst("");
        }
        List<String> out = new ArrayList<>();
        for (String piece : SEPARATOR.split(body)) {
            String flatPiece = flat(piece);
            if (!flatPiece.isEmpty()) {
                out.add(flatPiece);
            }
        }
        return out;
    }

    /** Words are the pieces of text with a letter or digit in them: a dash standing alone is not one. */
    private static int words(String piece) {
        int words = 0;
        for (String token : piece.split(" ")) {
            if (token.chars().anyMatch(Character::isLetterOrDigit)) {
                words++;
            }
        }
        return words;
    }

    /**
     * A section label: one to four words (an underscore separates words, as the model once wrote "GENERAL_STRUCTURE"),
     * at most 40 characters, and no sentence punctuation (a colon, semicolon, "!", "?", or a full stop ending a word).
     * Capitals are the prompt's business, not this check's: it does not judge them and does not change them.
     */
    static boolean isShortLabel(String section) {
        String label = section.strip();
        return !label.isEmpty() && label.length() <= MAX_LABEL_CHARS && !SENTENCE_PUNCTUATION.matcher(label).find()
                && label.split("[\\s_]+").length <= MAX_LABEL_WORDS;
    }

    /** All whitespace, line breaks included, reduced to single spaces: how a quote is compared with the CV. */
    static String flat(String text) {
        return text.replace(' ', ' ').replaceAll("[\\s\\p{Z}]+", " ").strip();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.isString() ? "" : value.asString().strip();
    }

    private static final class Counter {
        int produced;
        int kept;
        int quotesNotFound;
        int rewrites;
        int wording;
        int downgraded;
        int labels;
    }

    /** For tests: the patterns' case-insensitive reach, so a test can show what is and is not banned. */
    static boolean banned(String text) {
        return BANNED.matcher(text.toLowerCase(Locale.ROOT)).find();
    }
}
