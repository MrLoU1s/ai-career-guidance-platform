package com.careerguidance.backend.interest;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The interest check's settings (Decision 102, R-5; v2 plan 6.20, Sprint 6C). The Mini-IP's pilot setting and Sprint 6's question
 * pools are gone with them (R-6, item 6C.5).
 *
 * @param check the adaptive check's rules ({@link CheckEngine})
 */
@ConfigurationProperties("app.interest")
public record InterestProperties(Check check) {

    /**
     * @param minQuestions the check asks at least this many before it may stop (the opener included)
     * @param maxQuestions and at most this many, scenarios included
     * @param maxScenarios at most this many scenarios written by the model, at the end
     * @param lead the leading careers the next question must tell apart
     * @param outside and this many outside the lead, the best placed of each KeSCO major group the lead does not reach
     * @param outsideWeight how much each of those counts beside one in the lead
     * @param stableFor the check may stop when the five leading careers have not changed for this many answers
     * @param maxLines the say-back offers at most this many lines (the table keeps {@link InterestFacets#MAX})
     * @param maxTokens the cap on what the model writes for a scenario
     */
    public record Check(int minQuestions, int maxQuestions, int maxScenarios, int lead, int outside, double outsideWeight, int stableFor,
            int maxLines, int maxTokens) {

        public Check {
            if (maxTokens < 200) {
                throw new IllegalStateException("app.interest.check.max-tokens: at least 200");
            }
        }

        public CheckEngine.Settings engine() {
            return new CheckEngine.Settings(minQuestions, maxQuestions, maxScenarios, lead, outside, outsideWeight, stableFor, maxLines);
        }
    }

    public InterestProperties {
        check = check == null ? new Check(8, 16, 2, 8, 3, 0.25, 3, 8, 900) : check;
        check.engine();
    }
}
