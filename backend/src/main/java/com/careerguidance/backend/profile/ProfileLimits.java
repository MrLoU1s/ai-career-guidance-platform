package com.careerguidance.backend.profile;

/**
 * FR-02's caps: each entry has a length and each list a maximum count, "set so the combined profile
 * text stays within the selected embedding model's input limit" (G-f point 1).
 *
 * <p><b>Provisional.</b> The encoder is not chosen yet (Decision 29(c)), so these are set on the same
 * basis as the careers dataset's own caps ({@code curation-rules.json}): against the smaller candidate,
 * all-MiniLM-L6-v2, which truncates beyond 256 word pieces. The worst case here is 940 characters, below
 * the roughly 980 a career's encoded text may reach, so a profile and a career share one budget.
 * FR-02 acceptance test 3 is measured with the real tokenizer once the encoder is selected, and these
 * values revisited then.
 */
public final class ProfileLimits {

    public static final int MAX_SKILLS = 8;
    public static final int MAX_SKILL_LENGTH = 30;

    public static final int MAX_INTERESTS = 5;
    public static final int MAX_INTEREST_LENGTH = 40;

    public static final int MAX_PROGRAMME_LENGTH = 80;
    public static final int MAX_COURSES = 6;
    public static final int MAX_COURSE_LENGTH = 40;

    public static final int MAX_CONSTRAINTS = 3;
    public static final int MAX_CONSTRAINT_LENGTH = 60;

    /** The largest profile text these caps allow, in characters. */
    public static final int WORST_CASE_CHARACTERS = MAX_SKILLS * MAX_SKILL_LENGTH
            + MAX_INTERESTS * MAX_INTEREST_LENGTH
            + MAX_PROGRAMME_LENGTH + MAX_COURSES * MAX_COURSE_LENGTH
            + MAX_CONSTRAINTS * MAX_CONSTRAINT_LENGTH;

    private ProfileLimits() {
    }
}
