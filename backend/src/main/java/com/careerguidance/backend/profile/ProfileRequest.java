package com.careerguidance.backend.profile;

import static com.careerguidance.backend.profile.ProfileLimits.MAX_ASPIRATION_LENGTH;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_COURSES;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_COURSE_LENGTH;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_INTERESTS;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_INTEREST_LENGTH;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_PROGRAMME_LENGTH;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_SKILLS;
import static com.careerguidance.backend.profile.ProfileLimits.MAX_SKILL_LENGTH;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The whole profile as submitted from the Profile screen (Figure 4.15). Saving replaces all four groups.
 * Any group may be empty — a partial profile always saves (FR-02 rules) — but every entry that is sent
 * must be non-empty and within its cap, and each list within its count.
 *
 * <p>The skills are the record's skill entries (Decision 136). The sizes here only bound the request, so that a list carried over from
 * before the record's rule (30 skills of 40 characters) still saves; {@code ProfileService} holds a new skill to that rule.
 *
 * <p>The note ({@code aspiration}, Decision 73) is the student's own words about what they enjoy. Absent (null) it leaves a saved
 * note as it is, so a client that does not know the field cannot erase it; an empty or blank one removes it.
 *
 * <p>There is deliberately no field for grades or marks. A client that sends one has it ignored: it is
 * neither stored nor returned (FR-02 acceptance).
 */
public record ProfileRequest(
        @Size(max = 2 * MAX_SKILLS, message = ENTRIES) List<@NotBlank(message = EMPTY) @Size(max = 150, message = CHARACTERS) String> declaredSkills,
        @Size(max = MAX_INTERESTS, message = ENTRIES) List<@NotBlank(message = EMPTY) @Size(max = MAX_INTEREST_LENGTH, message = CHARACTERS) String> interests,
        @Valid CourseHistoryRequest courseHistory,
        List<@NotBlank(message = EMPTY) String> personalConstraints,
        @Size(max = MAX_ASPIRATION_LENGTH, message = CHARACTERS) String aspiration) {

    /** Messages the Profile screen can show as they are: each names the rule, never the rejected text. */
    static final String ENTRIES = "at most {max} entries";
    static final String CHARACTERS = "at most {max} characters";
    static final String EMPTY = "must not be empty";

    /** Absent groups are empty; surrounding spaces are not part of an entry, so "  " counts as empty. */
    public ProfileRequest {
        declaredSkills = stripped(declaredSkills);
        interests = stripped(interests);
        courseHistory = courseHistory == null ? new CourseHistoryRequest(null, List.of()) : courseHistory;
        personalConstraints = stripped(personalConstraints);
        aspiration = aspiration == null ? null : aspiration.strip();
    }

    /** A request that says nothing about the note, which leaves a saved note as it is. */
    public ProfileRequest(List<String> declaredSkills, List<String> interests, CourseHistoryRequest courseHistory,
            List<String> personalConstraints) {
        this(declaredSkills, interests, courseHistory, personalConstraints, null);
    }

    /** The degree programme (optional) and course or module names — no grades (G-f point 1). */
    public record CourseHistoryRequest(
            @Size(max = MAX_PROGRAMME_LENGTH, message = CHARACTERS) String programme,
            @Size(max = MAX_COURSES, message = ENTRIES) List<@NotBlank(message = EMPTY) @Size(max = MAX_COURSE_LENGTH, message = CHARACTERS) String> courses) {

        /** A programme left blank means no programme yet, not an invalid one. */
        public CourseHistoryRequest {
            programme = programme == null || programme.isBlank() ? null : programme.strip();
            courses = stripped(courses);
        }

        CourseHistory toCourseHistory() {
            return new CourseHistory(programme, courses);
        }
    }

    static List<String> stripped(List<String> entries) {
        if (entries == null) {
            return List.of();
        }
        return entries.stream().map(entry -> entry == null ? null : entry.strip()).toList();
    }
}
