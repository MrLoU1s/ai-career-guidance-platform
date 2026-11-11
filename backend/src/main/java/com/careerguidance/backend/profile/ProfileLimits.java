package com.careerguidance.backend.profile;

/**
 * FR-02's caps: each entry has a length and each list a maximum count. They were set at G-f point 1 "so the combined profile text stays
 * within the selected embedding model's input limit", against the smaller candidate encoder, all-MiniLM-L6-v2, which truncates beyond 256
 * word pieces: 8 skills and 5 interests. The encoder was then frozen as nomic-embed-text, whose context is 2,048 tokens (`ollama show`),
 * eight times as much, and the values were left as they were, marked provisional. Decision 127 (2026-11-06, at Muiyuro's word) raises
 * skills and interests to 30 each: the profile's skills and interests are what the ranking is shaped by, and a student with more than
 * eight of either was being told to throw some away.
 *
 * <p>Personal constraints have no caps because they are no longer text: they are a subset of the route
 * preferences in {@code curation-rules.json} (Decision 46; {@link RoutePreferences}), and they are never
 * encoded into the profile vector, so they take no part in this budget.
 *
 * <p>The worst case here is 2,720 characters, about 700 to 900 tokens, under half of the encoder's context, so a profile always fits.
 */
public final class ProfileLimits {

    public static final int MAX_SKILLS = 30;
    /** The record's rule for a skill since Decision 136, which keeps skills in one place ({@code RecordEntries.MAX_SKILL}). */
    public static final int MAX_SKILL_LENGTH = 40;

    public static final int MAX_INTERESTS = 30;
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
