package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.List;

import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;

/**
 * The reason a career is listed under "Careers linked to your interests", composed by rule from recorded things only: the student's own
 * interest result, the high-point codes O*NET publishes for the career's occupation, and, since Decision 89(e)(6), what decided the
 * career's place among the tasks the student answered (a Yes to the card of its unit group, a tick on a title card, the saved note
 * separating it from a career level with it). The language model never writes it, never sees the result or the cards, and the
 * sentences name no score, percentage, fit or verdict.
 *
 * <p>The C-2 sentence is Decision 83(g)(5), except that "O*NET" is used as an adjective, never a noun or a possessive, as the O*NET
 * trademark guidance asks (plan item C-2, 2026-10-23: "O*NET, a United States database, rates" became "The O*NET database, from the
 * United States, rates"). {T1} and {T2} are the student's two strongest interests and {H1} and {H2} the occupation's own first and
 * second high-point codes, each as the words of Decision 83(g)(3). An occupation O*NET gives one high-point code only is named by that
 * one: "highest on {H1}", without the "and {H2}" that has nothing to fill it. A career whose skills merge several occupations
 * (Decision 89(f)) says "the closest occupations it describes ({soc_title})".
 *
 * <p>Decision 89(e)(6): the sentences that apply come first, in this order, and "Why it is listed: " opens the first of all, so the
 * C-2 sentence then begins "Your strongest interests are ...": after a Yes, the task sentence; after a tick, the title-card sentence;
 * when the note placed the career above one otherwise level with it, the note sentence; then the C-2 sentence. With none of the three,
 * the reason is the C-2 sentence exactly as it was.
 */
final class InterestReason {

    /**
     * What decided the career's place.
     *
     * @param yesCardText the text of the task card of the career's unit group when the student answered it Yes, else null
     * @param ticked the student ticked the career on a title card
     * @param noteDecided the saved note placed the career above one otherwise level with it
     */
    record Basis(String yesCardText, boolean ticked, boolean noteDecided) {

        static final Basis NONE = new Basis(null, false, false);
    }

    private InterestReason() {
    }

    static String of(int[] scores, Occupation occupation) {
        return of(scores, occupation, Basis.NONE);
    }

    static String of(int[] scores, Occupation occupation, Basis basis) {
        List<InterestType> strongest = InterestScoring.strongest(scores);
        List<InterestType> high = occupation.highPoints();
        String highest = high.size() > 1 ? high.get(0).label() + " and " + high.get(1).label() : high.get(0).label();
        List<String> sentences = new ArrayList<>();
        if (basis.yesCardText() != null) {
            sentences.add("You said you would enjoy " + lowerFirst(basis.yesCardText())
                    + ", a task KeSCO-2022 lists for this career's occupational group.");
        }
        if (basis.ticked()) {
            sentences.add("You chose it from the careers KeSCO-2022 lists for that work.");
        }
        if (basis.noteDecided()) {
            sentences.add("Of the careers ranked level with it, it is the closest to what you said you enjoy.");
        }
        String interests = "your strongest interests are " + strongest.get(0).label() + " and " + strongest.get(1).label() + ".";
        sentences.add((sentences.isEmpty() ? interests : upperFirst(interests))
                + " The O*NET database, from the United States, rates the closest "
                + (occupation.merged() ? "occupations" : "occupation") + " it describes (" + occupation.socTitle() + ") highest on "
                + highest + ".");
        return "Why it is listed: " + String.join(" ", sentences);
    }

    private static String lowerFirst(String text) {
        return text.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + text.substring(1);
    }

    private static String upperFirst(String text) {
        return text.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + text.substring(1);
    }
}
