package com.careerguidance.backend.assistant;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The data the intent detection runs on, read from {@code datasets/assistant/intent-examples.json} (design record
 * items U1 and K4): the example phrases of each intent and the keyword rules that run before the vote. A file that
 * names an unknown intent, leaves an intent without phrases, or holds a rule that is not a regular expression stops the
 * backend at start-up instead of producing a router that silently ignores it.
 *
 * @param phrases the example phrases of each intent in the vote (never {@link Intent#ASK}, which is not a cluster)
 * @param rules the keyword rules, by intent, checked in the order of the map
 */
public record IntentRules(Map<Intent, List<String>> phrases, Map<Intent, List<Pattern>> rules) {

    /**
     * Rules run in this order: a message that is both distressed and about pay is treated as distressed, and a vague "what now?"
     * comes last, since its rule matches only a whole message that asks nothing else.
     */
    static final List<Intent> RULE_ORDER = List.of(Intent.DISTRESS, Intent.PAY_DEMAND, Intent.NEXT_STEP);

    public static IntentRules load(Path file, JsonMapper json) {
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.assistant.intent.examples-file", e);
        }
        Map<Intent, List<String>> phrases = new EnumMap<>(Intent.class);
        for (var entry : root.required("intents").properties()) {
            Intent intent = intentNamed(entry.getKey(), file);
            if (intent == Intent.ASK) {
                throw new IllegalStateException(file + ": ASK has no phrases in the vote; it is the fallback");
            }
            List<String> list = new ArrayList<>();
            entry.getValue().forEach(phrase -> list.add(phrase.asString()));
            if (list.isEmpty()) {
                throw new IllegalStateException(file + ": intent " + intent + " has no example phrases");
            }
            phrases.put(intent, List.copyOf(list));
        }
        Map<Intent, List<Pattern>> rules = new EnumMap<>(Intent.class);
        JsonNode keyword = root.get("keyword_rules");
        if (keyword != null) {
            for (var entry : keyword.properties()) {
                if (entry.getKey().startsWith("_")) {
                    continue;
                }
                Intent intent = intentNamed(entry.getKey(), file);
                List<Pattern> patterns = new ArrayList<>();
                for (JsonNode regex : entry.getValue()) {
                    try {
                        patterns.add(Pattern.compile(regex.asString()));
                    } catch (PatternSyntaxException e) {
                        throw new IllegalStateException(file + ": the " + intent + " rule '" + regex.asString()
                                + "' is not a regular expression", e);
                    }
                }
                rules.put(intent, List.copyOf(patterns));
            }
        }
        return new IntentRules(Map.copyOf(phrases), Map.copyOf(rules));
    }

    private static Intent intentNamed(String name, Path file) {
        try {
            return Intent.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(file + ": '" + name + "' is not an intent of the assistant", e);
        }
    }

    /** The first intent, in {@link #RULE_ORDER}, with a rule that matches the lower-cased message; null for none. */
    Intent matchingRule(String message) {
        String text = message.toLowerCase(java.util.Locale.ROOT);
        for (Intent intent : RULE_ORDER) {
            for (Pattern pattern : rules.getOrDefault(intent, List.of())) {
                if (pattern.matcher(text).find()) {
                    return intent;
                }
            }
        }
        return null;
    }
}
