package com.careerguidance.backend.auth;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The password rule (Decision 100(a), superseding FR-11 rule 8; v2 plan §6.16). A new password has 12 to 64
 * characters and at most 72 bytes in UTF-8 (as much as bcrypt reads), at least one lower-case letter, one
 * upper-case letter, one number and one special character (spaces are allowed but are not the special
 * character), is not a common password, and does not contain the local part of the student's email address.
 *
 * <p>"Common" means its core is on the bundled list ({@code passwords/common-passwords.txt}, SecLists' 10,000,
 * plus {@code passwords/local-words.txt}): the password lower-cased, with leading and trailing digits and symbols
 * stripped and common letter swaps undone, so that {@code Password1!} and {@code P@ssw0rd2026!} are refused. No
 * online breach service is asked (the password never leaves the server).
 *
 * <p>Only a password being <b>set</b> is checked. Sign-in compares against the stored hash and nothing else,
 * so an account whose password was set under the old rule of 8 characters still signs in, and meets this rule
 * the next time it sets one.
 */
public final class PasswordRules {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 64;
    public static final int MAX_BYTES = 72;

    /** One rule each; the screen's checklist names the first five in the same words. */
    public enum Rule {
        LENGTH("12 to 64 characters"),
        LOWER("a lower-case letter"),
        UPPER("an upper-case letter"),
        NUMBER("a number"),
        SPECIAL("a special character, such as ! or #"),
        BYTES(null),
        COMMON(null),
        EMAIL(null);

        private final String needs;

        Rule(String needs) {
            this.needs = needs;
        }
    }

    public static final String BYTES_MESSAGE =
            "Too long to store: at most " + MAX_BYTES + " bytes (an accented letter or emoji counts as more than one).";
    public static final String COMMON_MESSAGE =
            "This password is too common or too easy to guess. Choose a different one.";
    public static final String EMAIL_MESSAGE = "The password must not contain your email address.";

    /** Letter swaps undone before the list is compared. A digit 1 is tried as both i and l. */
    private static final Map<Character, Character> SYMBOL_SWAPS = Map.of('@', 'a', '$', 's', '!', 'i', '|', 'l', '+', 't');
    private static final Map<Character, Character> DIGIT_SWAPS = Map.of('0', 'o', '3', 'e', '4', 'a', '5', 's', '7', 't',
            '8', 'b');

    /** Shorter cores are left out of the list: an entry of all digits, such as 123456, normalises to nothing. */
    private static final int MIN_CORE = 3;

    private PasswordRules() {
    }

    public static boolean fitsHashingLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    /**
     * Every rule the password does not meet, in the checklist's order. {@code email} may be null (the
     * administrator's first password is checked against the administrator's address).
     */
    public static Set<Rule> unmet(String password, String email) {
        Set<Rule> unmet = EnumSet.noneOf(Rule.class);
        int length = password.codePointCount(0, password.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            unmet.add(Rule.LENGTH);
        }
        if (password.codePoints().noneMatch(Character::isLowerCase)) {
            unmet.add(Rule.LOWER);
        }
        if (password.codePoints().noneMatch(Character::isUpperCase)) {
            unmet.add(Rule.UPPER);
        }
        if (password.codePoints().noneMatch(Character::isDigit)) {
            unmet.add(Rule.NUMBER);
        }
        if (password.codePoints().noneMatch(PasswordRules::isSpecial)) {
            unmet.add(Rule.SPECIAL);
        }
        if (!fitsHashingLimit(password)) {
            unmet.add(Rule.BYTES);
        }
        if (isCommon(password)) {
            unmet.add(Rule.COMMON);
        }
        if (email != null && containsEmail(password, email)) {
            unmet.add(Rule.EMAIL);
        }
        return unmet;
    }

    public static boolean isAcceptable(String password, String email) {
        return unmet(password, email).isEmpty();
    }

    /**
     * The one sentence shown under the field: what is still needed, in the checklist's words, or else why the
     * password was refused. Null when every rule is met.
     */
    public static String message(Set<Rule> unmet) {
        List<String> needs = new ArrayList<>();
        for (Rule rule : unmet) {
            if (rule.needs != null) {
                needs.add(rule.needs);
            }
        }
        if (!needs.isEmpty()) {
            return "Needs " + joined(needs) + ".";
        }
        if (unmet.contains(Rule.BYTES)) {
            return BYTES_MESSAGE;
        }
        if (unmet.contains(Rule.COMMON)) {
            return COMMON_MESSAGE;
        }
        if (unmet.contains(Rule.EMAIL)) {
            return EMAIL_MESSAGE;
        }
        return null;
    }

    /** Not a letter, a digit or a space: punctuation, a symbol, or anything else typed. */
    static boolean isSpecial(int codePoint) {
        return !Character.isLetterOrDigit(codePoint) && !Character.isWhitespace(codePoint);
    }

    static boolean isCommon(String password) {
        Set<String> list = CommonList.WORDS;
        for (String core : cores(password)) {
            if (list.contains(core)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The local part of the address (before the @) anywhere in the password, ignoring case and letter swaps; also
     * each piece of it of four letters or more, split at dots, dashes, underscores and pluses ({@code jane.wanjiru}
     * refuses a password containing {@code wanjiru}).
     */
    static boolean containsEmail(String password, String email) {
        String address = email.strip().toLowerCase(Locale.ROOT);
        int at = address.indexOf('@');
        String local = at < 0 ? address : address.substring(0, at);
        Set<String> parts = new LinkedHashSet<>();
        if (local.length() >= MIN_CORE) {
            parts.add(local);
        }
        for (String piece : local.split("[._+\\-]+")) {
            if (piece.length() >= 4) {
                parts.add(piece);
            }
        }
        String lower = password.toLowerCase(Locale.ROOT);
        Set<String> forms = new HashSet<>(List.of(lower, swapAll(lower, 'i'), swapAll(lower, 'l')));
        for (String part : parts) {
            for (String form : forms) {
                if (form.contains(part)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The forms a password's core is compared in: stripped; stripped then swapped; and a leading swapped symbol
     * restored before stripping ({@code $ecret123!} gives {@code secret}).
     */
    static Set<String> cores(String password) {
        String lower = password.toLowerCase(Locale.ROOT);
        Set<String> cores = new HashSet<>();
        String stripped = strip(lower);
        cores.add(stripped);
        String leading = strip(swapLeadingSymbols(lower));
        for (char one : new char[] { 'i', 'l' }) {
            cores.add(swapAll(stripped, one));
            cores.add(swapAll(leading, one));
        }
        cores.removeIf(core -> core.length() < MIN_CORE);
        return cores;
    }

    /** Leading and trailing characters that are not letters removed. */
    static String strip(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && !Character.isLetter(text.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetter(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static String swapLeadingSymbols(String text) {
        StringBuilder out = new StringBuilder(text);
        for (int i = 0; i < out.length() && SYMBOL_SWAPS.containsKey(out.charAt(i)); i++) {
            out.setCharAt(i, SYMBOL_SWAPS.get(out.charAt(i)));
        }
        return out.toString();
    }

    private static String swapAll(String text, char one) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '1') {
                out.append(one);
            }
            else {
                out.append(SYMBOL_SWAPS.getOrDefault(c, DIGIT_SWAPS.getOrDefault(c, c)));
            }
        }
        return out.toString();
    }

    private static String joined(List<String> items) {
        if (items.size() == 1) {
            return items.get(0);
        }
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
    }

    /** Read once, on first use, from the two bundled files; each line normalised the same way as a password. */
    private static final class CommonList {

        static final Set<String> WORDS = load("passwords/common-passwords.txt", "passwords/local-words.txt");

        private static Set<String> load(String... resources) {
            Set<String> words = new HashSet<>();
            for (String resource : resources) {
                try (InputStream in = PasswordRules.class.getClassLoader().getResourceAsStream(resource)) {
                    if (in == null) {
                        throw new IllegalStateException("The bundled password list " + resource + " is missing.");
                    }
                    BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String entry = line.strip();
                        if (!entry.isEmpty() && !entry.startsWith("#")) {
                            words.addAll(cores(entry));
                        }
                    }
                }
                catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }
            return Set.copyOf(words);
        }
    }
}
