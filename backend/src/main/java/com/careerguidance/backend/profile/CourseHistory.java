package com.careerguidance.backend.profile;

import java.util.List;

/**
 * The degree programme plus an optional list of course or module names.
 * There is deliberately no grade or mark anywhere (FR-02; G-f point 1).
 */
public record CourseHistory(String programme, List<String> courses) {

    public static CourseHistory empty() {
        return new CourseHistory(null, List.of());
    }
}
