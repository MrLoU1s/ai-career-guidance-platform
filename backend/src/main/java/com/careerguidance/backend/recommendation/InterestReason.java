package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.List;

import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;

/**
 * The reason a career is listed under "Careers linked to your interests", composed by rule from recorded things only: the student's own
 * interest result, the high-point codes O*NET publishes for the career's occupation, and, since Decision 95(d), the facet the student
 * kept that lifted the career in the list. The sentences name no score, percentage, fit or verdict, and the model does not write them.
 *
 * <p>The C-2 sentence is Decision 83(g)(5), except that "O*NET" is used as an adjective, never a noun or a possessive, as the O*NET
 * trademark guidance asks (plan item C-2, 2026-10-23: "O*NET, a United States database, rates" became "The O*NET database, from the
 * United States, rates"). {T1} and {T2} are the student's two strongest interests and {H1} and {H2} the occupation's own first and
 * second high-point codes, each as the words of Decision 83(g)(3). An occupation O*NET gives one high-point code only is named by that
 * one: "highest on {H1}", without the "and {H2}" that has nothing to fill it. A career whose skills merge several occupations
 * (Decision 89(f)) says "the closest occupations it describes ({soc_title})".
 *
 * <p>Decision 95(d): when a kept facet lifted the career (it is among the first of the pool under that facet), the facet sentence comes
 * first, "Why it is listed: " opens it, and the C-2 sentence then begins "Your strongest interests are ...". Otherwise the reason is the
 * C-2 sentence exactly as it was.
 */
final class InterestReason {

    private InterestReason() {
    }

    static String of(int[] scores, Occupation occupation) {
        return of(scores, occupation, null);
    }

    /** @param facet the kept facet that lifted the career, or null */
    static String of(int[] scores, Occupation occupation, String facet) {
        List<InterestType> strongest = InterestScoring.strongest(scores);
        List<InterestType> high = occupation.highPoints();
        String highest = high.size() > 1 ? high.get(0).label() + " and " + high.get(1).label() : high.get(0).label();
        List<String> sentences = new ArrayList<>();
        if (facet != null && !facet.isBlank()) {
            sentences.add("It is among the careers closest to something you kept about the work you enjoy: “"
                    + facet.strip().replaceAll("[.\\s]+$", "") + "”.");
        }
        String interests = "your strongest interests are " + strongest.get(0).label() + " and " + strongest.get(1).label() + ".";
        sentences.add((sentences.isEmpty() ? interests : upperFirst(interests))
                + " The O*NET database, from the United States, rates the closest "
                + (occupation.merged() ? "occupations" : "occupation") + " it describes (" + occupation.socTitle() + ") highest on "
                + highest + ".");
        return "Why it is listed: " + String.join(" ", sentences);
    }

    /**
     * Decision 102(g), R-7: under the picture method a career is listed for the kinds of work it shares with what the student wants,
     * and the reason names them, in the kinds' own plain words, and nothing else: no interest type, no score, no fit. A kind the student
     * would rather avoid is never one (the scorer names only kinds they want).
     */
    static String ofKinds(List<com.careerguidance.backend.picture.WorkKinds.Kind> kinds) {
        return ofKinds(kinds, List.of());
    }

    /**
     * As above, with the strands the career carries that the student wants named first (Decision 146), each with its field: "it
     * involves AI and data, within computing, and computers and software, which you said you want".
     */
    static String ofKinds(List<com.careerguidance.backend.picture.WorkKinds.Kind> kinds, List<String> strandLabels) {
        if (kinds.isEmpty() && strandLabels.isEmpty()) {
            return "Why it is listed: it is among the careers closest to the kinds of work you said you want.";
        }
        List<String> named = new ArrayList<>(strandLabels.stream().map(InterestReason::lowerFirst).toList());
        kinds.forEach(k -> named.add(lowerFirst(k.label())));
        String joined = named.size() == 1 ? named.get(0) : String.join(", ", named.subList(0, named.size() - 1)) + " and "
                + named.get(named.size() - 1);
        return "Why it is listed: it involves " + joined + ", which you said you want.";
    }

    private static String lowerFirst(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + text.substring(1);
    }

    private static String upperFirst(String text) {
        return text.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + text.substring(1);
    }
}
