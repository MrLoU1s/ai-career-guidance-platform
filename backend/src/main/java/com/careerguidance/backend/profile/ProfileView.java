package com.careerguidance.backend.profile;

import java.util.List;

/**
 * The four attribute groups of FR-02 as the student sees them, and nothing else: no identifiers,
 * no completeness percentage, no score (G-f point 9).
 */
public record ProfileView(List<String> declaredSkills, List<String> interests, CourseHistory courseHistory,
        List<String> personalConstraints, String aspiration) {

    /** A profile with no note. The note is the student's own words about what they enjoy, or null (Decision 73). */
    public ProfileView(List<String> declaredSkills, List<String> interests, CourseHistory courseHistory,
            List<String> personalConstraints) {
        this(declaredSkills, interests, courseHistory, personalConstraints, null);
    }

    static ProfileView of(StudentProfile profile) {
        return new ProfileView(profile.getDeclaredSkills(), profile.getInterests(), profile.getCourseHistory(),
                profile.getPersonalConstraints(), profile.getAspiration());
    }

    static ProfileView empty() {
        return new ProfileView(List.of(), List.of(), CourseHistory.empty(), List.of(), null);
    }
}
