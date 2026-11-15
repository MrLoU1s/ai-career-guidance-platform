package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.recommendation.DirectionActs;
import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestChecks;
import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.picture.PictureSummary;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * The block of the prompt that tells the model who it is talking to (design record items P1 and P2): the student's
 * programme, skills, interests, the kinds of work their interest check leans towards and what they kept from it (Decision 95(e),
 * which reverses Decision 83(c)'s "never given to the model" under consent version 4), their route preferences, the titles of
 * their last recommendations and what their last CV coaching found missing. It is there only so the answer can be tailored; it is never a source of facts about careers and
 * never the basis of a fit score (FR-04's non-outputs hold in chat).
 *
 * <p>Everything here is read for the one {@code userId} the turn carries, which comes from the token: no student's
 * profile, recommendations or review can reach another student's prompt (design record 3.9). The text is the student's
 * own, so it is cleaned of anything that could close the block or pass as an instruction, and it is cut to a token
 * budget (about 1.7 tokens a word, measured 2026-10-10) by dropping the last parts first.
 */
@Component
public class StudentContext {

    /** Estimated tokens a word costs; the figure the CV review's limits were set with. */
    static final double TOKENS_PER_WORD = 1.7;

    private static final Map<String, String> ROUTE_PREFERENCES = Map.of(
            "avoid-internship", "avoid a compulsory internship or pupillage",
            "avoid-exam", "avoid extra professional or licensure exams");

    /** The latest recommendation's top three, by rank, for the profile's owner only. */
    private static final String LAST_RECOMMENDATIONS = """
            SELECT c.title
            FROM recommendation_items i
              JOIN recommendations r ON r.recommendation_id = i.recommendation_id
              JOIN student_profiles p ON p.student_profile_id = r.student_profile_id
              JOIN career_records c ON c.career_id = i.career_id
            WHERE p.user_id = ?
              AND r.recommendation_id = (SELECT max(r2.recommendation_id) FROM recommendations r2
                                         WHERE r2.student_profile_id = p.student_profile_id)
            ORDER BY i.rank
            LIMIT 3""";

    /**
     * The latest CV coaching of the caller (Decision 98): the career or the job it was for, and the requirements it found not shown,
     * or only partly. A run whose evidence is not stored yet says nothing.
     */
    private static final String LAST_CV_REVIEW = """
            SELECT COALESCE(r.job_title, c.title, r.target_title) AS title,
                   (SELECT string_agg(req->>'text', '; ')
                    FROM jsonb_array_elements(COALESCE(r.parts->'requirements'->'items', '[]'::jsonb)) req
                    WHERE NOT EXISTS (SELECT 1 FROM jsonb_array_elements(COALESCE(r.parts->'evidence'->'items', '[]'::jsonb)) e
                                      WHERE e->>'requirement' = req->>'id' AND e->>'status' = 'shown')) AS not_shown
            FROM coaching_runs r LEFT JOIN career_records c ON c.career_id = r.career_id
            WHERE r.user_id = ? AND r.parts->'evidence'->>'status' = 'done'
            ORDER BY r.created_at DESC, r.coaching_run_id DESC
            LIMIT 1""";

    private final ProfileService profiles;
    private final JdbcTemplate jdbc;
    private final AssistantProperties.StudentBlock settings;
    private final InterestChecks interestResults;
    private final InterestFacets facets;

    public StudentContext(ProfileService profiles, JdbcTemplate jdbc, AssistantProperties settings, InterestChecks interestResults,
            InterestFacets facets) {
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.settings = settings.studentBlock();
        this.interestResults = interestResults;
        this.facets = facets;
    }

    /** The titles of the top three of the caller's latest recommendation, best first; empty if they have none. */
    public List<String> lastRecommendedCareers(long userId) {
        return jdbc.queryForList(LAST_RECOMMENDATIONS, String.class, userId);
    }

    public boolean enabled() {
        return settings.enabled();
    }

    /** The block for this student, or null when they have shared nothing yet or the block is switched off. */
    public String blockFor(long userId) {
        return blockFor(userId, settings.maxTokens());
    }

    /**
     * As above with the budget the caller names: the interest check's questions are written from a larger one than a conversation's
     * (Decision 152), so that more of what the student told the platform reaches the model.
     */
    public String blockFor(long userId, int maxTokens) {
        if (!settings.enabled()) {
            return null;
        }
        List<String> recommended = jdbc.queryForList(LAST_RECOMMENDATIONS, String.class, userId);
        String cvCareer = null;
        String cvNotShown = null;
        List<Map<String, Object>> review = jdbc.queryForList(LAST_CV_REVIEW, userId);
        if (!review.isEmpty()) {
            cvCareer = (String) review.get(0).get("title");
            cvNotShown = (String) review.get(0).get("not_shown");
        }
        // Decision 141(b): the picture's own kinds of work, wanted and avoided; the retired six-type leaning only when there is no picture
        List<String> wanted = List.of();
        List<String> avoided = List.of();
        List<String> strands = List.of();
        if (picture != null && careerPictures != null) {
            var pic = picture.current(userId);
            wanted = PictureSummary.wanted(pic, careerPictures.kinds(), 5);
            avoided = PictureSummary.avoided(pic, careerPictures.kinds(), 3);
            // Decision 146: the strands within their field, after the kinds
            strands = PictureSummary.wantedStrands(pic, careerPictures.strands(), 3);
        }
        if (wanted.isEmpty() && avoided.isEmpty()) {
            wanted = interestResults.summary(userId).map(result -> result.leaning().stream().map(InterestType::label).toList())
                    .orElse(List.of());
        }
        // Decision 150: the directions beyond the catalogue the student acted on, so a conversation builds on them and does not repeat them
        List<String> directionsActed = acts == null ? List.of() : acts.actedOn(userId, 4);
        return compose(profiles.view(userId), recommended, cvCareer, cvNotShown, wanted, avoided, strands, facets.forPrompt(userId),
                directionsActed, maxTokens);
    }

    private DirectionActs acts;

    /** What the student did with directions beyond the catalogue (Decision 150), when the platform records it. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setActs(DirectionActs acts) {
        this.acts = acts;
    }

    private StudentPicture picture;
    private CareerPictures careerPictures;

    /** The student's picture (Decision 141(b)), when the picture method runs. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setPicture(StudentPicture picture, CareerPictures careerPictures) {
        this.picture = picture;
        this.careerPictures = careerPictures;
    }

    /** The kinds of work an interest result leans towards, strongest first, as words; none for a flat result. No number is given. */
    static List<String> leaning(int[] scores) {
        return InterestScoring.flat(scores) ? List.of() : InterestScoring.leaning(scores).stream().map(InterestType::label).toList();
    }

    /** As below, for a student with no interest result and no facet. */
    static String compose(ProfileView profile, List<String> recommended, String cvCareer, String cvNotShown, int maxTokens) {
        return compose(profile, recommended, cvCareer, cvNotShown, List.of(), List.of(), maxTokens);
    }

    /**
     * Builds the block from what was read. Parts, in the order they are kept when the budget is short: programme,
     * skills, interests, the interest check's kinds of work, the facets kept from it, route preferences, recent recommendations,
     * last CV review. A list is cut item by item to fit; a part that cannot fit at all is left out. Null when nothing is left.
     */
    static String compose(ProfileView profile, List<String> recommended, String cvCareer, String cvNotShown, List<String> leaning,
            List<String> keptFacets, int maxTokens) {
        return compose(profile, recommended, cvCareer, cvNotShown, leaning, List.of(), keptFacets, maxTokens);
    }

    /** As above, with the kinds of work the student would rather avoid (Decision 141(b)). */
    static String compose(ProfileView profile, List<String> recommended, String cvCareer, String cvNotShown, List<String> wanted,
            List<String> avoided, List<String> keptFacets, int maxTokens) {
        return compose(profile, recommended, cvCareer, cvNotShown, wanted, avoided, List.of(), keptFacets, maxTokens);
    }

    /** As above, with the strands within their field the student wants (Decision 146). */
    static String compose(ProfileView profile, List<String> recommended, String cvCareer, String cvNotShown, List<String> wanted,
            List<String> avoided, List<String> strands, List<String> keptFacets, int maxTokens) {
        return compose(profile, recommended, cvCareer, cvNotShown, wanted, avoided, strands, keptFacets, List.of(), maxTokens);
    }

    /** As above, with the directions beyond the catalogue the student acted on (Decision 150), after the last CV coaching. */
    static String compose(ProfileView profile, List<String> recommended, String cvCareer, String cvNotShown, List<String> wanted,
            List<String> avoided, List<String> strands, List<String> keptFacets, List<String> directionsActed, int maxTokens) {
        List<String> parts = new ArrayList<>();
        CourseHistory history = profile.courseHistory();
        add(parts, maxTokens, "Programme: ", history == null ? List.of() : single(history.programme()));
        add(parts, maxTokens, "Skills: ", clean(profile.declaredSkills()));
        add(parts, maxTokens, "Interests: ", clean(profile.interests()));
        add(parts, maxTokens, "The work they want most, from the interest check and what they kept: ", wanted);
        add(parts, maxTokens, "Would rather avoid: ", avoided);
        add(parts, maxTokens, "Within their field, the strands they want: ", strands);
        List<String> kept = new ArrayList<>();
        for (String facet : keptFacets) {
            String text = InterestFacets.clean(facet).replaceAll("[.;\\s]+$", "");
            if (!text.isEmpty()) {
                kept.add(text);
            }
        }
        if (!kept.isEmpty()) {
            add(parts, maxTokens, "Kept about the work they enjoy or would rather avoid: ", List.of(String.join("; ", kept)));
        }
        List<String> routes = new ArrayList<>();
        for (String id : profile.personalConstraints()) {
            if (ROUTE_PREFERENCES.containsKey(id)) {
                routes.add(ROUTE_PREFERENCES.get(id));
            }
        }
        add(parts, maxTokens, "Would like to ", routes);
        add(parts, maxTokens, "Last recommended careers: ", clean(recommended));
        if (cvCareer != null && cvNotShown != null && !cvNotShown.isBlank()) {
            add(parts, maxTokens, "Last CV coaching, for " + clean(cvCareer) + ", did not show yet: ",
                    clean(List.of(cvNotShown.split(";"))));
        }
        add(parts, maxTokens, "Directions beyond the catalogue they acted on (coached a CV for, practised an interview for, or aimed a CV "
                + "at; do not suggest them again, build on them): ", clean(directionsActed));
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    /** Adds "label item, item." with as many items as the budget allows after the parts already there. */
    private static void add(List<String> parts, int maxTokens, String label, List<String> items) {
        for (int count = items.size(); count > 0; count--) {
            String candidate = label + String.join(", ", items.subList(0, count)) + ".";
            if (estimatedTokens(String.join(" ", parts) + " " + candidate) <= maxTokens) {
                parts.add(candidate);
                return;
            }
        }
    }

    static int estimatedTokens(String text) {
        String stripped = text.strip();
        return stripped.isEmpty() ? 0 : (int) Math.ceil(stripped.split("\\s+").length * TOKENS_PER_WORD);
    }

    private static List<String> single(String value) {
        return value == null ? List.of() : clean(List.of(value));
    }

    private static List<String> clean(List<String> values) {
        List<String> cleaned = new ArrayList<>();
        for (String value : values) {
            String text = clean(value);
            if (!text.isEmpty()) {
                cleaned.add(text);
            }
        }
        return cleaned;
    }

    /**
     * The student's own words, made safe to sit in the prompt: no brackets, braces, angle brackets, backticks or control
     * characters (so nothing can close the block or pose as a marker), one line, and no longer than a profile entry may be.
     */
    static String clean(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replaceAll("[\\p{Cntrl}\\[\\]{}<>`]", " ").replaceAll("\\s+", " ").strip();
        return text.length() > 80 ? text.substring(0, 80).strip() : text;
    }
}
