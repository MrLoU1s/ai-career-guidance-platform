package com.careerguidance.backend.recommendation;

import java.util.List;

import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;

/**
 * The reason a career is listed under "Careers linked to your interests", composed by rule from two recorded things only: the
 * student's own interest result and the high-point codes O*NET publishes for the career's occupation (Decision 81(a), Decision
 * 83(g)(5)). The language model never writes it, never sees the result, and the sentence names no score, percentage, fit or
 * verdict.
 *
 * <p>The sentence is Decision 83(g)(5), except that "O*NET" is used as an adjective, never a noun or a possessive, as the O*NET trademark
 * guidance asks (plan item C-2, 2026-10-23: "O*NET, a United States database, rates" became "The O*NET database, from the United
 * States, rates"). {T1} and {T2} are the student's two strongest interests and {H1} and {H2} the
 * occupation's own first and second high-point codes, each as the words of Decision 83(g)(3). An occupation O*NET gives one
 * high-point code only is named by that one: "highest on {H1}", without the "and {H2}" that has nothing to fill it.
 */
final class InterestReason {

    private InterestReason() {
    }

    static String of(int[] scores, Occupation occupation) {
        List<InterestType> strongest = InterestScoring.strongest(scores);
        List<InterestType> high = occupation.highPoints();
        String highest = high.size() > 1 ? high.get(0).label() + " and " + high.get(1).label() : high.get(0).label();
        return "Why it is listed: your strongest interests are " + strongest.get(0).label() + " and " + strongest.get(1).label()
                + ". The O*NET database, from the United States, rates the closest occupation it describes (" + occupation.socTitle()
                + ") highest on " + highest + ".";
    }
}
