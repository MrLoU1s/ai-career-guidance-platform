package com.careerguidance.backend.interest;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The interest check's settings. The pool the questions are written to separate is not here: it is the rule file's
 * {@code recommender.diversity.pool}, so the questions and the list always look at the same careers.
 *
 * @param questions the adaptive second part (Decision 95)
 * @param pilot whether the end of the check offers the anonymous Strathmore pilot box (Decision 89(d)); off unless the researcher turns it on
 */
@ConfigurationProperties("app.interest")
public record InterestProperties(Questions questions, Pilot pilot) {

    /**
     * @param maxQuestions at most this many questions (8, the plan's); then the model writes the facets
     * @param maxFacets at most this many facets in a say-back (6; the table holds 6)
     * @param tasksPerCareer the KeSCO tasks the prompt carries for each candidate career
     * @param descriptionChars the characters of each candidate's description the prompt carries
     * @param maxTokens the cap on what the model writes for one question or for the facets
     */
    public record Questions(int maxQuestions, int maxFacets, int tasksPerCareer, int descriptionChars, int maxTokens) {

        public Questions {
            if (maxQuestions < 1 || maxQuestions > 12 || maxFacets < 1 || maxFacets > InterestFacets.MAX || tasksPerCareer < 1
                    || descriptionChars < 40 || maxTokens < 200) {
                throw new IllegalStateException("app.interest.questions: 1 to 12 questions, 1 to " + InterestFacets.MAX
                        + " facets, at least one task and 40 characters a career, and at least 200 tokens");
            }
        }
    }

    public record Pilot(boolean enabled) {
    }

    public InterestProperties {
        questions = questions == null ? new Questions(8, 6, 6, 320, 900) : questions;
        pilot = pilot == null ? new Pilot(false) : pilot;
    }
}
