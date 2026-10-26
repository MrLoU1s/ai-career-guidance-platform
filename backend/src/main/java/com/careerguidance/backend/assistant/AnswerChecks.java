package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.careerguidance.backend.conversation.AnswerCheck;
import com.careerguidance.backend.conversation.AnswerUnavailableException;

/**
 * The check of a guidance answer after the model has written it (v2 plan 6.5 step 4, 6.8 layer 5; Decision 92(f), (h), (i)), with no
 * model call. In order:
 * <ol>
 * <li>the closing "Follow-up questions:" list is taken off the text and kept as up to three questions for buttons;</li>
 * <li>a marker must name a source shown in this conversation: {@code [n]} a passage, {@code [Wn]} a web page; any other is removed,
 *     and the answer is never failed over its markers (Decision 66(d));</li>
 * <li>a web address that is not one of the conversation's sources is removed, since the sources are listed under the answer;</li>
 * <li>a sentence that scores the student or gives a fit label is removed (FR-04's non-outputs hold in chat);</li>
 * <li>a sentence that states a figure specific to Kenya (pay, a fee, cluster points, a cut-off, a grade) with no marker is
 *     removed (v2 plan 4: no unsourced Kenya-specific fact);</li>
 * <li>in an answer to a question about pay, demand or chances, a sentence that predicts demand or chances, or gives pay, with no
 *     marker is removed too: the pay rule's safety net (M-K4).</li>
 * </ol>
 * What was removed is counted for the message's notes; nothing of the text is logged. Sentences are found by their full stops, so
 * the removals are a net under the rules, not a reading of meaning.
 */
public final class AnswerChecks {

    /**
     * @param text the answer to store and show
     * @param citedPassages the passage numbers its markers use, each once, in order of first use
     * @param citedWeb likewise for web pages
     * @param followUps the questions offered as buttons
     * @param removed what the check took out, by kind, for the message's notes
     */
    public record Checked(String text, List<Integer> citedPassages, List<Integer> citedWeb, List<String> followUps,
            Map<String, Integer> removed) {
    }

    static final int MAX_FOLLOW_UPS = 3;
    static final int MAX_FOLLOW_UP_LENGTH = 120;

    /** Said in place of the figures the check left out. */
    static final String LEFT_OUT = "I left out a figure I could not find a source for.";

    private static final Pattern FOLLOW_UPS = Pattern.compile("(?im)^[ \\t*_#]*follow[- ]?up questions?[ \\t*_]*:[ \\t*_]*$");
    private static final Pattern ITEM = Pattern.compile("^\\s*(?:[-*•]|\\d{1,2}[.)])\\s+(.+)$");

    private static final Pattern WEB_RUN = Pattern.compile("\\[\\s*W\\s*(\\d{1,4})\\s*\\]", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANY_MARKER = Pattern.compile("\\[\\s*(?:W\\s*)?\\d{1,6}(?:\\s*,\\s*\\d{1,6})*\\s*\\]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\\])\"']+");

    private static final Pattern FIT = Pattern.compile("(?i)\\b\\d{1,3}(?:\\.\\d+)?\\s?%\\s*(?:match|fit|suit|compatib)"
            + "|\\b(?:match|fit|suitability|compatibility)\\s+(?:score|rating|percentage|level)\\b"
            + "|\\byou(?:'re| are)\\s+(?:an?\\s+)?(?:good|great|strong|perfect|excellent|ideal|natural|poor|weak|bad)\\s+(?:fit|match)\\b"
            + "|\\b(?:good|great|strong|perfect|excellent|ideal|poor|weak|best)\\s+(?:fit|match)\\s+for\\s+you\\b"
            + "|\\byou\\s+(?:score|scored|rate|rated)\\s+\\d"
            + "|\\b\\d{1,3}\\s?(?:/|out of)\\s?(?:10|100)\\b.{0,40}\\b(?:fit|match|suit)");

    private static final String MONEY = "(?:\\b(?:ksh|kshs|kes|sh)\\.?\\s?\\d|\\d[\\d,.]*\\s?(?:ksh|kshs|kes|shillings|bob)\\b"
            + "|(?:us)?\\$\\s?\\d|\\b\\d[\\d,.]*\\s?(?:usd|dollars)\\b)";
    private static final Pattern KENYA_FIGURE = Pattern.compile("(?i)" + MONEY
            + "|\\b(?:cluster|cut-?off|weighted)\\s+(?:points?|score|weight)\\b.{0,60}\\d"
            + "|\\d.{0,40}\\b(?:cluster|cut-?off)\\s+(?:points?|score)\\b"
            + "|\\bmean\\s+grade\\s+(?:of\\s+)?[a-e][+-]?(?![a-z])"
            + "|\\b(?:fees?|tuition)\\b.{0,40}\\d|\\d.{0,20}\\b(?:fees?|tuition)\\b"
            + "|\\b(?:salary|salaries|wages?|earnings?|stipend)\\b.{0,50}\\d");
    private static final Pattern PREDICTION = Pattern.compile("(?i)" + MONEY
            + "|\\b(?:high|low|growing|strong|huge|great|rising|increasing)\\s+demand\\b|\\bin\\s+(?:high\\s+|great\\s+)?demand\\b"
            + "|\\b(?:good|high|great|excellent|low|slim|strong)\\s+(?:chances?|prospects|odds)\\b"
            + "|\\bwill\\s+(?:easily\\s+|surely\\s+|definitely\\s+)?(?:get|find|land)\\s+(?:a\\s+)?job\\b"
            + "|\\b(?:easy|hard|difficult)\\s+to\\s+(?:get|find|land)\\s+(?:a\\s+)?job\\b"
            + "|\\b(?:job|labou?r)\\s+market\\b.{0,40}\\b(?:growing|booming|competitive|saturated|strong|weak)\\b"
            + "|\\b(?:well|highly|poorly|best|better)[- ]paid\\b|\\bhigh[- ]paying\\b|\\bpays?\\s+(?:well|more|less|the\\s+most)\\b");

    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])[\"')\\]*_]*\\s+(?=[\"'(*_]*[A-Z0-9\\[])");

    private AnswerChecks() {
    }

    /**
     * @param text what the model wrote, as it finished
     * @param cutOff the output cap stopped it; the half-written end is cut back to the last whole sentence (Decision 48(c))
     * @param knownPassages the passage numbers this conversation has shown, this turn's included
     * @param knownWeb likewise for web pages
     * @param knownUrls the web addresses of those pages
     * @param pay the student's message asked about pay, demand or chances
     * @throws AnswerUnavailableException when no text with a letter in it is left: nothing usable came back
     */
    public static Checked check(String text, boolean cutOff, Set<Integer> knownPassages, Set<Integer> knownWeb, Set<String> knownUrls,
            boolean pay) {
        String answer = text == null ? "" : text.strip();
        if (cutOff) {
            answer = AnswerCheck.trimToLastCompleteEnd(answer);
        }
        Map<String, Integer> removed = new LinkedHashMap<>();
        List<String> followUps = new ArrayList<>();
        answer = takeFollowUps(answer, followUps);

        // web markers first, so the passages' check never reads [W2] as a number
        Matcher web = WEB_RUN.matcher(answer);
        StringBuilder out = new StringBuilder();
        List<Integer> citedWeb = new ArrayList<>();
        int webRemoved = 0;
        while (web.find()) {
            int number = Integer.parseInt(web.group(1));
            if (knownWeb.contains(number)) {
                web.appendReplacement(out, Matcher.quoteReplacement("[W" + number + "]"));
                if (!citedWeb.contains(number)) {
                    citedWeb.add(number);
                }
            } else {
                web.appendReplacement(out, "");
                webRemoved++;
            }
        }
        web.appendTail(out);
        answer = out.toString();
        AnswerCheck.Checked passages = AnswerCheck.markers(answer, knownPassages);
        answer = passages.text();
        count(removed, "markers", webRemoved + passages.removed());

        Matcher link = LINK.matcher(answer);
        StringBuilder linked = new StringBuilder();
        int links = 0;
        while (link.find()) {
            String found = link.group().replaceAll("[.,;:!?]+$", "");
            if (knownUrls.stream().anyMatch(url -> url.equalsIgnoreCase(found) || url.equalsIgnoreCase(found + "/"))) {
                link.appendReplacement(linked, Matcher.quoteReplacement(link.group()));
            } else {
                link.appendReplacement(linked, Matcher.quoteReplacement(link.group().substring(found.length())));
                links++;
            }
        }
        link.appendTail(linked);
        answer = linked.toString();
        count(removed, "links", links);

        int[] fit = {0};
        int[] figures = {0};
        int[] predictions = {0};
        answer = filterSentences(answer, sentence -> {
            if (FIT.matcher(sentence).find()) {
                fit[0]++;
                return false;
            }
            boolean marked = ANY_MARKER.matcher(sentence).find();
            if (!marked && KENYA_FIGURE.matcher(sentence).find()) {
                figures[0]++;
                return false;
            }
            if (pay && !marked && PREDICTION.matcher(sentence).find()) {
                predictions[0]++;
                return false;
            }
            return true;
        });
        count(removed, "fit_labels", fit[0]);
        count(removed, "unsourced_figures", figures[0]);
        count(removed, "pay_predictions", predictions[0]);
        if (figures[0] > 0 && hasLetters(answer)) {
            answer = answer + "\n\n" + LEFT_OUT;
        }
        answer = tidy(answer);
        if (!citedWeb.isEmpty()) {
            answer = labelWeb(answer);
        }
        if (!hasLetters(answer)) {
            if (!removed.isEmpty()) {
                // everything the model wrote was a claim the rules forbid; the caller says so in the platform's own words
                return new Checked("", List.of(), List.of(), List.of(), removed);
            }
            throw new AnswerUnavailableException("the model's answer failed the sanity check");
        }
        String checked = answer;
        List<Integer> stillWeb = citedWeb.stream().filter(n -> checked.contains("[W" + n + "]")).toList();
        List<Integer> stillPassages = AnswerCheck.markers(checked, knownPassages).cited();
        return new Checked(checked, stillPassages, stillWeb, followUps, removed);
    }

    /** Takes the closing list of follow-up questions off the answer, keeping up to three tidy ones. */
    static String takeFollowUps(String answer, List<String> into) {
        Matcher heading = FOLLOW_UPS.matcher(answer);
        int at = -1;
        int after = -1;
        while (heading.find()) {
            at = heading.start();
            after = heading.end();
        }
        if (at < 0) {
            return answer;
        }
        for (String line : answer.substring(after).split("\n")) {
            Matcher item = ITEM.matcher(line);
            if (!item.matches()) {
                continue;
            }
            String question = InputScreen.neutralise(item.group(1).replaceAll("[*_`]", "").replaceAll("\\s+", " ")).strip();
            if (question.isEmpty() || question.length() > MAX_FOLLOW_UP_LENGTH || LINK.matcher(question).find()
                    || ANY_MARKER.matcher(question).find()) {
                continue;
            }
            if (into.stream().noneMatch(q -> q.equalsIgnoreCase(question)) && into.size() < MAX_FOLLOW_UPS) {
                into.add(question);
            }
        }
        return answer.substring(0, at).strip();
    }

    /**
     * The web tier's label (v2 plan 6.6): an answer that cites a web page has the line "From the web" before the first paragraph that
     * does. A heading the model put later is moved up to there, and one it left out is added, so no web fact sits above its label.
     */
    static String labelWeb(String answer) {
        List<String> paragraphs = new ArrayList<>(List.of(answer.split("\n\n")));
        int firstWeb = -1;
        for (int i = 0; i < paragraphs.size() && firstWeb < 0; i++) {
            if (WEB_RUN.matcher(paragraphs.get(i)).find()) {
                firstWeb = i;
            }
        }
        int heading = -1;
        for (int i = 0; i < paragraphs.size() && heading < 0; i++) {
            if (FROM_THE_WEB.matcher(paragraphs.get(i).split("\n", 2)[0]).matches()) {
                heading = i;
            }
        }
        if (firstWeb < 0 || (heading >= 0 && heading <= firstWeb)) {
            return answer;
        }
        if (heading >= 0) {
            String[] lines = paragraphs.get(heading).split("\n", 2);
            if (lines.length > 1 && !lines[1].isBlank()) {
                paragraphs.set(heading, lines[1]);
            } else {
                paragraphs.remove(heading);
            }
        }
        paragraphs.set(firstWeb, AssistantPrompt.FROM_THE_WEB + "\n" + paragraphs.get(firstWeb));
        return String.join("\n\n", paragraphs);
    }

    private static final Pattern FROM_THE_WEB = Pattern.compile("(?i)^[ \\t*_#]*from the web[ \\t*_:]*$");

    /** The text with every sentence the test refuses taken out; a line left empty goes, and paragraphs keep their breaks. */
    private static String filterSentences(String text, java.util.function.Predicate<String> keep) {
        List<String> paragraphs = new ArrayList<>();
        for (String paragraph : text.split("\n\\s*\n")) {
            List<String> lines = new ArrayList<>();
            for (String line : paragraph.split("\n")) {
                String[] sentences = SENTENCE_END.split(line);
                List<String> kept = new ArrayList<>();
                for (String sentence : sentences) {
                    if (keep.test(sentence)) {
                        kept.add(sentence.strip());
                    }
                }
                String rebuilt = String.join(" ", kept).strip();
                // a list item whose sentences all went leaves no bullet behind
                if (!rebuilt.isEmpty() && !rebuilt.matches("^\\s*(?:[-*•]|\\d{1,2}[.)])\\s*$")) {
                    lines.add(leadOf(line, rebuilt));
                }
            }
            if (!lines.isEmpty()) {
                paragraphs.add(String.join("\n", lines));
            }
        }
        return String.join("\n\n", paragraphs);
    }

    /** A kept line keeps its list bullet when the first sentence, which carried it, was removed. */
    private static String leadOf(String original, String rebuilt) {
        Matcher bullet = Pattern.compile("^(\\s*(?:[-*•]|\\d{1,2}[.)])\\s+)").matcher(original);
        if (bullet.find() && !rebuilt.startsWith(bullet.group(1).strip())) {
            return bullet.group(1) + rebuilt;
        }
        return rebuilt;
    }

    private static String tidy(String text) {
        return text.replaceAll("[ \\t]+([.,;:!?])", "$1").replaceAll("[ \\t]{2,}", " ").replaceAll("\n{3,}", "\n\n").strip();
    }

    private static boolean hasLetters(String text) {
        return text != null && text.codePoints().anyMatch(Character::isLetter);
    }

    private static void count(Map<String, Integer> removed, String kind, int n) {
        if (n > 0) {
            removed.put(kind, n);
        }
    }
}
