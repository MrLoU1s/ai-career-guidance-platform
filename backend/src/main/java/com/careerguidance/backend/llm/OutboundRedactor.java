package com.careerguidance.backend.llm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimisation by rule (Decision 90; v2 plan 6.3): everything that leaves the server for the hosted model passes through here
 * first, and the model never sees an email address, a phone number, or an identity number. The platform does not store a
 * student's name, and the student block leaves out the account's email, so these patterns are the last line of defence for
 * what a student types or a CV contains, not the first.
 *
 * <p>Masking never blocks a request and never fails: a pattern is a net, not a judgement (paraphrase gets through any
 * pattern, which is why the consent statement names what is sent). A placeholder is a bracketed phrase that cannot be taken
 * for an instruction or a citation marker.
 */
public final class OutboundRedactor {

    static final String EMAIL_MASK = "[email removed]";
    static final String PHONE_MASK = "[phone removed]";
    static final String ID_MASK = "[ID number removed]";
    static final String LINK_MASK = "[link removed]";

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}");

    /** 07XX XXX XXX and 01XX XXX XXX, with or without +254 or 254, spaces, dots or dashes between the digits. */
    private static final Pattern PHONE_KENYA = Pattern.compile("(?<![\\d+])(?:\\+?254|0)[ .\\-]?[17](?:[ .\\-]?\\d){8}(?!\\d)");

    /** A plus sign and a country code, then two to five groups of digits ("+44 20 7946 0958", "+1 (555) 123-4567"). */
    private static final Pattern PHONE_INTERNATIONAL = Pattern.compile("(?<![\\w+])\\+\\d{1,3}(?:[ .\\-]?\\(?\\d{1,4}\\)?){2,5}(?!\\d)");

    /** The "00" dialling prefix instead of a plus sign, written without separators. */
    private static final Pattern PHONE_DOUBLE_ZERO = Pattern.compile("(?<![\\d+])00\\d{8,13}(?!\\d)");

    /** A number that follows the words that introduce an identity or passport number ("ID no: 12345678", "passport A1234567"). */
    private static final Pattern ID_AFTER_WORDS = Pattern.compile(
            "(?i)\\b(id|i\\.d\\.|identity|national id|id number|id no\\.?|id card|passport|passport no\\.?|passport number)\\b"
                    + "([^\\n\\d]{0,24})([A-Z]{0,2}\\d{6,9})(?!\\d)");

    /** Eight digits written together, which is a Kenyan national identity number's length; money and years are not. */
    private static final Pattern ID_EIGHT_DIGITS = Pattern.compile("(?<![\\d,.])\\d{8}(?![\\d,]|\\.\\d)");

    /** Letters and seven digits, the shape of a passport number ("A1234567", "AK1234567"). */
    private static final Pattern PASSPORT = Pattern.compile("(?<![A-Za-z0-9])[A-Z]{1,2}\\d{7}(?![A-Za-z0-9])");

    /** A KCSE index number: the centre and candidate numbers, a slash and the year ("12345678101/2020"). */
    private static final Pattern INDEX_NUMBER = Pattern.compile("(?<![\\d/])\\d{8,11}/\\d{4}(?!\\d)");

    private static final Pattern LINK = Pattern.compile("(?i)(?:https?://|www\\.)[^\\s)>\\]]+|\\b(?:[a-z]{2,3}\\.)?linkedin\\.com/\\S+|\\bgithub\\.com/\\S+");

    /** How many lines at the top of a CV are its contact block; links there are the student's own profiles. */
    private static final int CV_HEADER_LINES = 12;

    private OutboundRedactor() {
    }

    /** The text with every email address, phone number and identity number masked. Null stays null. */
    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = EMAIL.matcher(text).replaceAll(EMAIL_MASK);
        masked = PHONE_KENYA.matcher(masked).replaceAll(PHONE_MASK);
        masked = PHONE_INTERNATIONAL.matcher(masked).replaceAll(PHONE_MASK);
        masked = PHONE_DOUBLE_ZERO.matcher(masked).replaceAll(PHONE_MASK);
        masked = INDEX_NUMBER.matcher(masked).replaceAll(ID_MASK);
        masked = maskAfterWords(masked);
        masked = ID_EIGHT_DIGITS.matcher(masked).replaceAll(ID_MASK);
        return PASSPORT.matcher(masked).replaceAll(ID_MASK);
    }

    private static String maskAfterWords(String text) {
        Matcher matcher = ID_AFTER_WORDS.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1) + matcher.group(2) + ID_MASK));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * A CV's text for the model: {@link #redact} everywhere, and the links in its contact block (the first lines) as well,
     * since those are the student's own profile pages. Links further down, such as a project's repository, stay: they are
     * what the review reads.
     */
    public static String redactCv(String cvText) {
        if (cvText == null || cvText.isEmpty()) {
            return cvText;
        }
        String[] lines = cvText.split("\n", -1);
        for (int i = 0; i < lines.length && i < CV_HEADER_LINES; i++) {
            lines[i] = LINK.matcher(lines[i]).replaceAll(LINK_MASK);
        }
        return redact(String.join("\n", lines));
    }

    /**
     * A chat-completions message with its text masked: a plain string, or the text parts of a list of parts (an image part
     * is left as it is: its contact block cannot be masked, which is why a scanned CV carries its own warning).
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> redactMessage(Map<String, Object> message) {
        Map<String, Object> out = new LinkedHashMap<>(message);
        Object content = message.get("content");
        if (content instanceof String text) {
            out.put("content", redact(text));
        } else if (content instanceof List<?> parts) {
            List<Object> masked = new ArrayList<>();
            for (Object part : parts) {
                if (part instanceof Map<?, ?> map && map.get("text") instanceof String text) {
                    Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) map);
                    copy.put("text", redact(text));
                    masked.add(copy);
                } else {
                    masked.add(part);
                }
            }
            out.put("content", masked);
        }
        // an earlier round's tool calls are sent back too: the arguments the model wrote are masked like any other text
        if (message.get("tool_calls") instanceof List<?> calls) {
            List<Object> masked = new ArrayList<>();
            for (Object call : calls) {
                if (call instanceof Map<?, ?> map && map.get("function") instanceof Map<?, ?> function
                        && function.get("arguments") instanceof String arguments) {
                    Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) map);
                    Map<String, Object> maskedFunction = new LinkedHashMap<>((Map<String, Object>) function);
                    maskedFunction.put("arguments", redact(arguments));
                    copy.put("function", maskedFunction);
                    masked.add(copy);
                } else {
                    masked.add(call);
                }
            }
            out.put("tool_calls", masked);
        }
        return out;
    }
}
