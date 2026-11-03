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
     * @param pool which careers the question writer is given (Decision 100(c)): {@code fixed}, the list's own pool as before, or
     *        {@code moving}, a broad start that each tapped answer moves; {@code fixed} until the comparison of item 6.6 says otherwise
     * @param moving the moving pool's starting rule
     */
    public record Questions(int maxQuestions, int maxFacets, int tasksPerCareer, int descriptionChars, int maxTokens, PoolMode pool,
            Moving moving) {

        public Questions {
            pool = pool == null ? PoolMode.FIXED : pool;
            moving = moving == null ? new Moving(8, 0.3, 12) : moving;
            if (maxQuestions < 1 || maxQuestions > 12 || maxFacets < 1 || maxFacets > InterestFacets.MAX || tasksPerCareer < 1
                    || descriptionChars < 40 || maxTokens < 200) {
                throw new IllegalStateException("app.interest.questions: 1 to 12 questions, 1 to " + InterestFacets.MAX
                        + " facets, at least one task and 40 characters a career, and at least 200 tokens");
            }
        }
    }

    /** Decision 100(c): the question writer's pool. */
    public enum PoolMode {
        FIXED, MOVING
    }

    /**
     * @param perGroup at most this many careers of one KeSCO sub-major group, in the start and after each tap
     * @param floor the correlation a career needs to enter the starting pool
     * @param minimum when fewer careers reach the floor, the starting pool is filled to this many from below it
     */
    public record Moving(int perGroup, double floor, int minimum) {

        public Moving {
            if (perGroup < 1 || floor < -1 || floor > 1 || minimum < 1) {
                throw new IllegalStateException("app.interest.questions.moving: at least one career a group, a floor from -1 to 1,"
                        + " and a minimum of at least one");
            }
        }
    }

    public record Pilot(boolean enabled) {
    }

    public InterestProperties {
        questions = questions == null ? new Questions(8, 6, 6, 320, 900, PoolMode.FIXED, null) : questions;
        pilot = pilot == null ? new Pilot(false) : pilot;
    }
}
