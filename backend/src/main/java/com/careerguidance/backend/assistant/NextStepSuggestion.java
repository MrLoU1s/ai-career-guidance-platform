package com.careerguidance.backend.assistant;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * The dashboard's one suggestion (item J2): what the student could do next, from where they are, by fixed rules and with
 * no model call. In order: set the profile up in a conversation (item J1, the welcome of a first sign-in); see the careers matched
 * to it; review the CV for the top career; practise an interview for the top career (item G3). When none applies there is no
 * suggestion. Everything is read for the one student the token names.
 */
@Component
public class NextStepSuggestion {

    /** The start of the two suggestions about the top career; the career's title follows (the next_steps tool reads it back). */
    static final String REVIEW_FOR = "Coach your CV for ";
    static final String PRACTISE_FOR = "Practise an interview for ";

    private static final String TOP_RECOMMENDED = """
            SELECT i.career_id, c.title
            FROM recommendation_items i
              JOIN recommendations r ON r.recommendation_id = i.recommendation_id
              JOIN student_profiles p ON p.student_profile_id = r.student_profile_id
              JOIN career_records c ON c.career_id = i.career_id
            WHERE p.user_id = ?
              AND r.recommendation_id = (SELECT max(r2.recommendation_id) FROM recommendations r2
                                         WHERE r2.student_profile_id = p.student_profile_id)
            ORDER BY i.rank
            LIMIT 1""";

    private final ProfileService profiles;
    private final JdbcTemplate jdbc;

    public NextStepSuggestion(ProfileService profiles, JdbcTemplate jdbc) {
        this.profiles = profiles;
        this.jdbc = jdbc;
    }

    /** The suggestion for this student, or null when the rules have none. */
    public NextStep forUser(long userId) {
        ProfileView profile = profiles.view(userId);
        CourseHistory history = profile.courseHistory();
        boolean programme = history != null && history.programme() != null && !history.programme().isBlank();
        if (!programme || profile.declaredSkills().isEmpty()) {
            return NextStep.start(NextStep.ONBOARDING, "Set up your profile by answering a few questions");
        }
        List<Map<String, Object>> top = jdbc.queryForList(TOP_RECOMMENDED, userId);
        if (top.isEmpty()) {
            return NextStep.open(NextStep.RECOMMENDATIONS, "See the careers matched to your profile", null);
        }
        String title = (String) top.get(0).get("title");
        String careerId = (String) top.get(0).get("career_id");
        Integer reviews = jdbc.queryForObject("SELECT count(*) FROM coaching_runs WHERE user_id = ?", Integer.class, userId);
        if (reviews == null || reviews == 0) {
            return NextStep.open(NextStep.CV_REVIEW, REVIEW_FOR + title, careerId);
        }
        // a session of version 1 (a conversation) or of version 2 (Decision 99)
        Integer sessions = jdbc.queryForObject("SELECT count(*) FROM (SELECT user_id FROM conversations WHERE kind = 'INTERVIEW' "
                + "UNION ALL SELECT user_id FROM interview_sessions) s WHERE s.user_id = ?", Integer.class, userId);
        if (sessions == null || sessions == 0) {
            return NextStep.open(NextStep.INTERVIEW, PRACTISE_FOR + title, careerId);
        }
        return null;
    }
}
