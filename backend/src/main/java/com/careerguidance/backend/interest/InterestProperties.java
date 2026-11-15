package com.careerguidance.backend.interest;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The interest check's settings (Decision 102, R-5; v2 plan 6.20, Sprint 6C; Decision 146). The Mini-IP's pilot setting and Sprint 6's
 * question pools are gone with them (R-6, item 6C.5).
 *
 * @param check the adaptive check's rules ({@link CheckEngine})
 */
@ConfigurationProperties("app.interest")
public record InterestProperties(Check check) {

    /**
     * @param minQuestions the first layer asks at least this many before it may close (the opener included)
     * @param maxKindQuestions and at most this many about the kinds of work
     * @param maxQuestions the whole check asks at most this many, strand questions, the outside question and scenarios included
     * @param modelMin after the bank's questions, the model writes at least this many from the student's picture and answers
     *        (Decision 151), unless it cannot be asked
     * @param modelMax and at most this many; between the two it stops once the five leading careers have held for {@code stableFor}
     *        answers
     * @param lead the leading careers the next question must tell apart
     * @param outside how many careers from outside the lead, the best placed of each KeSCO major group the lead does not reach, the one
     *        framed question from outside the student's area is chosen for (Decision 146)
     * @param stableFor the first layer may close when the five leading careers have not changed for this many answers
     * @param maxLines the say-back offers at most this many lines about kinds of work (the table keeps {@link InterestFacets#MAX})
     * @param maxTokens the cap on what the model writes for one question
     * @param maxFields the second layer runs when the leading careers sit in at most this many fields (Decision 146)
     * @param strandMin the second layer asks at least this many strand questions
     * @param strandMax and at most this many
     */
    public record Check(int minQuestions, int maxKindQuestions, int maxQuestions, int modelMin, int modelMax, int lead, int outside, int stableFor,
            int maxLines, int maxTokens, int maxFields, int strandMin, int strandMax) {

        public Check {
            if (maxTokens < 200) {
                throw new IllegalStateException("app.interest.check.max-tokens: at least 200");
            }
        }

        public CheckEngine.Settings engine() {
            return new CheckEngine.Settings(minQuestions, maxKindQuestions, maxQuestions, modelMin, modelMax, lead, outside, stableFor, maxLines,
                    maxFields, strandMin, strandMax);
        }
    }

    public InterestProperties {
        check = check == null ? new Check(8, 12, 36, 10, 16, 8, 3, 3, 8, 900, 2, 3, 6) : check;
        check.engine();
    }
}
