package com.careerguidance.backend.profile;

/**
 * FR-02's caps: each entry has a length and each list a maximum count, "set so the combined profile
 * text stays within the selected embedding model's input limit" (G-f point 1).
 *
 * <p>Personal constraints have no caps because they are no longer text: they are a subset of the route
 * preferences in {@code curation-rules.json} (Decision 46; {@link RoutePreferences}), and they are never
 * encoded into the profile vector, so they take no part in this budget.
 *
 * <p><b>Provisional.</b> These were set against the smaller candidate encoder, all-MiniLM-L6-v2, which truncates
 * beyond 256 word pieces, before the encoder was frozen (nomic-embed-text, task 5.1.b). They have not been re-set
 * against it and may be conservative for it, which is safe (conformance item #26). The worst case here is 760
 * characters, below the roughly 980 a career's encoded text may reach, so a profile and a career share one
 * budget. FR-02 acceptance test 3 is still to be measured with the real tokenizer, and these values revisited then.
 */
public final class ProfileLimits {

    public static final int MAX_SKILLS = 8;
    public static final int MAX_SKILL_LENGTH = 30;

    public static final int MAX_INTERESTS = 5;
    public static final int MAX_INTEREST_LENGTH = 40;

    public static final int MAX_PROGRAMME_LENGTH = 80;
    public static final int MAX_COURSES = 6;
    public static final int MAX_COURSE_LENGTH = 40;

    /**
     * The note a student may keep about what they enjoy, in their own words (Decision 73). It is ranked on its own, not added to the
     * profile text below, so it takes no part in that budget; 400 characters is well inside the encoder's input.
     */
    public static final int MAX_ASPIRATION_LENGTH = 400;

    /** The largest profile text these caps allow, in characters. */
    public static final int WORST_CASE_CHARACTERS = MAX_SKILLS * MAX_SKILL_LENGTH
            + MAX_INTERESTS * MAX_INTEREST_LENGTH
            + MAX_PROGRAMME_LENGTH + MAX_COURSES * MAX_COURSE_LENGTH;

    private ProfileLimits() {
    }
}
