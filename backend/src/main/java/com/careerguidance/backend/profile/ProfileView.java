package com.careerguidance.backend.profile;

import java.util.List;

/**
 * The four attribute groups of FR-02 as the student sees them, and nothing else: no identifiers,
 * no completeness percentage, no score (G-f point 9).
 */
public record ProfileView(List<String> declaredSkills, List<String> interests, CourseHistory courseHistory,
        List<String> personalConstraints) {

    static ProfileView of(StudentProfile profile) {
        return new ProfileView(profile.getDeclaredSkills(), profile.getInterests(), profile.getCourseHistory(),
                profile.getPersonalConstraints());
    }

    static ProfileView empty() {
        return new ProfileView(List.of(), List.of(), CourseHistory.empty(), List.of());
    }
}
