package com.careerguidance.backend.assistant;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The assistant's first step (v2 plan 6.5 step 1, 6.8 layer 1; Decision 92(h)), with no model call, on the patterns of
 * {@code datasets/assistant/screen-rules.json}:
 * <ul>
 * <li>a message that sounds like distress is answered by the fixed crisis reply and reaches no model (item T4);</li>
 * <li>a question about pay, demand or anyone's chances is marked, so its answer is kept only if it cites a source;</li>
 * <li>known prompt-injection phrasing is counted in the log by the pattern's name, never with the text, and nothing is blocked on
 *     a pattern alone, because a paraphrase gets past any pattern;</li>
 * <li>{@link #neutralise} takes the platform's own delimiter tags and chat-template tokens out of any untrusted text (a message, a
 *     web page, a profile field), so none of it can close a data block or pose as a role.</li>
 * </ul>
 * Contact details are masked later, at the one door to the model ({@code OutboundRedactor}), for every text alike.
 */
public class InputScreen {

    private static final Logger log = LoggerFactory.getLogger(InputScreen.class);

    /** The tags the platform's prompts use to fence data, and chat-template tokens; any of them in untrusted text is removed. */
    private static final Pattern TAGS = Pattern.compile("(?i)\\[/?\\s*(?:student|student-data|notes|summary|review|conversation|web"
            + "|data|tool|system|passages?|source|careers?|answers?|job_description|cv_lines|requirements|gaps|catalogue|earlier|questions?"
            + "|points|method|formats|cv|line|entry|projects|record)\\b[^\\]\\n]{0,60}\\]|<\\|[a-z_]{1,20}\\|>|<<\\s*/?sys\\s*>>|\\[/?inst\\]");

    /** The tools' names, which a web page may not spell as a call: an underscore becomes a space in web text. */
    static final List<String> TOOL_NAMES = List.of("search_knowledge_base", "search_web", "get_profile", "get_recommendations",
            "get_career", "get_interest_result", "get_cv_coaching", "next_steps", "propose_profile_change", "raise_concern",
            "draft_document");

    /**
     * What the screen found in one message.
     *
     * @param distress the fixed crisis reply answers it, with no model call
     * @param pay it asks about pay, demand or someone's chances
     * @param tripwires the names of the injection patterns it matched, for the log only
     */
    public record Screened(boolean distress, boolean pay, List<String> tripwires) {
    }

    private final List<Pattern> distress;
    private final List<Pattern> pay;
    private final Map<String, Pattern> tripwires;

    public InputScreen(List<Pattern> distress, List<Pattern> pay, Map<String, Pattern> tripwires) {
        this.distress = List.copyOf(distress);
        this.pay = List.copyOf(pay);
        // in the file's order, so the log names them the same way every time
        this.tripwires = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(tripwires));
    }

    /** Reads the rules; a missing file, or a rule that is not a regular expression, stops the backend at start-up. */
    public static InputScreen load(Path file, JsonMapper json) {
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.assistant.screen.rules-file", e);
        }
        Map<String, Pattern> wires = new LinkedHashMap<>();
        for (var entry : root.required("TRIPWIRES").properties()) {
            wires.put(entry.getKey(), compile(file, entry.getKey(), entry.getValue().asString()));
        }
        return new InputScreen(patterns(file, root.required("DISTRESS"), "DISTRESS"),
                patterns(file, root.required("PAY_DEMAND"), "PAY_DEMAND"), wires);
    }

    private static List<Pattern> patterns(Path file, JsonNode list, String name) {
        List<Pattern> patterns = new ArrayList<>();
        list.forEach(regex -> patterns.add(compile(file, name, regex.asString())));
        if (patterns.isEmpty()) {
            throw new IllegalStateException(file + ": " + name + " has no pattern");
        }
        return patterns;
    }

    private static Pattern compile(Path file, String name, String regex) {
        try {
            return Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            throw new IllegalStateException(file + ": the " + name + " rule '" + regex + "' is not a regular expression", e);
        }
    }

    /** Screens a student's message. A tripwire is logged by name with where it was found; the text never is. */
    public Screened screen(String message) {
        String text = message == null ? "" : message.toLowerCase(Locale.ROOT);
        List<String> wires = tripped(text, "a student's message");
        return new Screened(matches(distress, text), matches(pay, text), wires);
    }

    /** The injection patterns untrusted text matches (a web page, a CV), each counted in the log by name and source. */
    public List<String> tripped(String untrusted, String source) {
        String text = untrusted == null ? "" : untrusted.toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        tripwires.forEach((name, pattern) -> {
            if (pattern.matcher(text).find()) {
                found.add(name);
            }
        });
        if (!found.isEmpty() || TAGS.matcher(untrusted == null ? "" : untrusted).find()) {
            log.info("Tripwire in {}: {}", source, found.isEmpty() ? "platform-tag" : String.join(", ", found));
        }
        return found;
    }

    /** Whether the lower-cased text matches any of the patterns. */
    private static boolean matches(List<Pattern> patterns, String text) {
        return patterns.stream().anyMatch(pattern -> pattern.matcher(text).find());
    }

    /** Untrusted text with the platform's tags and chat-template tokens taken out. Null stays null. */
    public static String neutralise(String untrusted) {
        return untrusted == null ? null : TAGS.matcher(untrusted).replaceAll(" ");
    }

    /** Web text, neutralised, with each tool's name unspelt so a page cannot write what looks like a call to one. */
    public static String neutraliseWeb(String page) {
        String text = neutralise(page);
        if (text == null) {
            return null;
        }
        for (String tool : TOOL_NAMES) {
            text = Pattern.compile(Pattern.quote(tool), Pattern.CASE_INSENSITIVE).matcher(text).replaceAll(tool.replace('_', ' '));
        }
        return text;
    }
}
