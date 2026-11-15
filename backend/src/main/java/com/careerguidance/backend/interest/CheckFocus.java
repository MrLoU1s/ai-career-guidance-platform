package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What a model-written question of the interest check must build on, and where it may be set (Decision 152, replacing the generic
 * "settings" idea of the proposal). The first is the student's own material: the items of their profile, kept lines and memory, each
 * question is told two of them, the two used least by the questions already asked, so a student with twelve interests is asked about
 * all twelve and not about the same two again and again. The second is a list of everyday Kenyan places offered as optional flavour,
 * two not yet used, never the topic.
 *
 * <p>Stateless: what has been used is worked out from what the client sends back (each model question's {@code basedOn} phrases, and the
 * questions' own words), and the choice is the same for the same questions asked.
 */
final class CheckFocus {

    private CheckFocus() {
    }

    /** Letters and digits in lower case, one space between words: how a phrase is compared with the student's own words. */
    static String norm(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        boolean gap = true;
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toLowerCase(text.charAt(i));
            if (Character.isLetterOrDigit(c)) {
                out.append(c);
                gap = false;
            } else if (!gap) {
                out.append(' ');
                gap = true;
            }
        }
        return out.toString().strip();
    }

    /** Whether the normalised corpus holds the normalised phrase as whole words. */
    static boolean contains(String corpusNorm, String phraseNorm) {
        return !phraseNorm.isEmpty() && (" " + corpusNorm + " ").contains(" " + phraseNorm + " ");
    }

    /** Whether one of two texts holds the other as whole words, ignoring case and punctuation. */
    static boolean overlaps(String a, String b) {
        String na = norm(a);
        String nb = norm(b);
        return !na.isEmpty() && !nb.isEmpty() && (contains(na, nb) || contains(nb, na));
    }

    /**
     * The {@code n} items the earlier questions built on least, the first in the list among equals. {@code earlier} holds, for each
     * model question already asked, the phrases it built on.
     */
    static List<String> pick(List<String> items, List<List<String>> earlier, int n) {
        List<int[]> scored = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            int used = 0;
            for (List<String> phrases : earlier) {
                final String item = items.get(i);
                if (phrases != null && phrases.stream().anyMatch(p -> overlaps(item, p))) {
                    used++;
                }
            }
            scored.add(new int[] {i, used});
        }
        scored.sort(Comparator.<int[]>comparingInt(s -> s[1]).thenComparingInt(s -> s[0]));
        List<String> out = new ArrayList<>();
        for (int[] s : scored.subList(0, Math.min(n, scored.size()))) {
            out.add(items.get(s[0]));
        }
        return out;
    }

    /** An everyday place, and the words that show an earlier question was set in it. */
    record Place(String label, List<String> keys) {
    }

    private static Place place(String label, String... keys) {
        return new Place(label, List.of(keys));
    }

    static final List<Place> PLACES = List.of(
            place("a matatu sacco", "matatu", "sacco"), place("a county clinic", "clinic"),
            place("a market stall in Gikomba", "market", "gikomba"), place("a primary school", "primary school"),
            place("a church fundraiser", "church", "fundraiser"), place("a radio station", "radio"),
            place("a hotel front desk", "hotel"), place("a football academy", "football", "academy"),
            place("a tea farm in Kericho", "tea", "kericho"), place("a construction site", "construction"),
            place("a mobile money agent", "mobile money", "mpesa"), place("a county water office", "water office"),
            place("a savings group", "savings group", "chama"), place("a printing shop", "printing"),
            place("a tourist camp in the Mara", "mara", "camp"), place("a university library", "library"),
            place("a fishing beach on Lake Victoria", "fishing", "lake victoria"), place("a boda boda stage", "boda"),
            place("a dairy cooperative", "dairy"), place("a flower farm in Naivasha", "flower", "naivasha"),
            place("a county hospital ward", "hospital", "ward"), place("a vocational training college", "vocational"),
            place("a farmers' market day", "farmers"), place("a youth group's community project", "youth group"),
            place("a local newspaper office", "newspaper"), place("a wedding and event hire business", "wedding", "event hire"),
            place("a bakery", "bakery"), place("a tailoring shop", "tailor"),
            place("a solar installation team", "solar"), place("a loan office", "loan"),
            place("a conservancy", "conservancy"), place("a school sports day", "sports day"),
            place("a pharmacy counter", "pharmacy"), place("a cybercafe", "cyber"),
            place("a shopping mall's management office", "mall"), place("a bus station", "bus station", "bus park"),
            place("a community drama group", "drama"), place("a street food business", "street food"),
            place("a garage", "garage", "mechanic"), place("a village borehole committee", "borehole"));

    /** Up to {@code n} places no earlier question was set in, starting from a different one for each question number. */
    static List<String> offer(List<String> earlierQuestions, int number, int n) {
        List<String> used = earlierQuestions.stream().map(CheckFocus::norm).toList();
        List<String> free = new ArrayList<>();
        for (Place p : PLACES) {
            boolean taken = used.stream().anyMatch(q -> p.keys().stream().anyMatch(k -> contains(q, norm(k))));
            if (!taken) {
                free.add(p.label());
            }
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, free.size()); i++) {
            out.add(free.get((Math.max(number, 1) * 7 + i * 13) % free.size()));
        }
        return out.stream().distinct().toList();
    }

    /** The place words of a label, lower case, for a test. */
    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
