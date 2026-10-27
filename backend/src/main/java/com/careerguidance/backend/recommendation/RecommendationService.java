package com.careerguidance.backend.recommendation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.recommendation.CareerRanking.Ranking;
import com.careerguidance.backend.recommendation.CareerRanking.UnavailableNowException;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * FR-04 / UC-04 (specification Part 4): rank the active careers against the caller's own profile, attach route notes
 * to the ranking that comes back, store the result, and return the careers without their scores.
 *
 * <p>The order of work matters. The profile is read, and found sufficient or not, before anything is sent anywhere.
 * The ranking is asked for with no database transaction open, because it is an HTTP call to another service. Route
 * preferences are used only after the ranking exists, and only to build notes: they are never sent to the recommender
 * and never change its order (Decision 46). The result is stored in one transaction, only once every career in it has
 * been found among the active careers, so a ranking that cannot be shown whole is never stored.
 *
 * <p>Nothing here logs a profile, a ranking or a preference (DR-04, DR-08).
 */
public class RecommendationService {

    private final StudentProfileRepository profiles;
    private final CareerRanking ranking;
    private final RouteNotes routeNotes;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final InterestResults interestResults;
    private final OccupationInterests occupationInterests;
    private final InterestFacets interestFacets;

    public RecommendationService(StudentProfileRepository profiles, CareerRanking ranking, RouteNotes routeNotes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, InterestResults interestResults,
            OccupationInterests occupationInterests, InterestFacets interestFacets) {
        this.profiles = profiles;
        this.ranking = ranking;
        this.routeNotes = routeNotes;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.interestResults = interestResults;
        this.occupationInterests = occupationInterests;
        this.interestFacets = interestFacets;
    }

    /** What the card needs from a career record, plus the two flags the notes are checked against. */
    private record Career(String careerId, String title, String industry, String description, String requiredSkills,
            String entryRoutes, boolean routeInternship, boolean routeExam) {
    }

    /**
     * @throws ProfileInsufficientException the profile has no programme or no declared skill
     * @throws UnavailableNowException no ranking can be produced, or it cannot be shown whole; nothing was stored
     */
    public RecommendationView recommend(Long userId) {
        StudentProfile profile = profiles.findByUserId(userId).orElseThrow(ProfileInsufficientException::new);
        CourseHistory history = profile.getCourseHistory();
        if (history.programme() == null || history.programme().isBlank() || profile.getDeclaredSkills().isEmpty()) {
            throw new ProfileInsufficientException();
        }

        // Three of the four attribute groups, and no route preference: the request has no field for one.
        Ranking ranked = ranking.rank(new ProfileAttributes(history.programme(), history.courses(),
                profile.getDeclaredSkills(), profile.getInterests()));

        Map<String, Career> careers = shownWhole(ranked);

        store(profile.getId(), ranked);
        return viewOf(ranked, careers, profile.getPersonalConstraints());
    }

    /**
     * Decision 73: the careers closest to the note the student saved about what they enjoy, ranked on its own with the same
     * recommender and the same top five, never mixed into the main ranking. Not stored (no requirement keeps it), and route
     * preferences add notes here as they do there.
     *
     * @throws AspirationMissingException the student has saved no note
     * @throws UnavailableNowException no ranking can be produced, or it cannot be shown whole
     */
    public RecommendationView closeToWhatYouEnjoy(Long userId) {
        StudentProfile profile = profiles.findByUserId(userId).orElseThrow(AspirationMissingException::new);
        String note = profile.getAspiration();
        if (note == null || note.isBlank()) {
            throw new AspirationMissingException();
        }
        Ranking ranked = ranking.rankAspiration(note);
        return viewOf(ranked, shownWhole(ranked), profile.getPersonalConstraints());
    }

    /**
     * Decision 83(b) and Decision 95(d): "Careers linked to your interests", ranked by O*NET's own method and apart from the first list,
     * which it never touches. The student's six interest scores are compared with the six interest ratings of each active career's
     * O*NET occupation by Pearson's correlation (the shapes, not the levels); a career whose correlation is negative is left out; the
     * first {@code recommender.diversity.pool} of the rest are the pool. When the student kept facets, the pool's order is fused with
     * its order by closeness to them ({@link InterestRanking}); each facet is placed by the recommender on its own, and its refusal
     * leaves the pool's own order. The list is then kept to at most {@code maxPerUnitGroup} of one unit group (Decision 78) and to the
     * same number as the first list. Each carries the reason it is listed. Not stored, needs no profile, and shows no correlation.
     *
     * @throws InterestResultMissingException the student has not taken the check
     */
    public InterestListView linkedToYourInterests(Long userId) {
        InterestResults.Result result = interestResults.find(userId).orElseThrow(InterestResultMissingException::new);
        int[] scores = result.scores();
        Map<String, String> unitGroup = new HashMap<>();
        jdbc.query("SELECT career_id, kesco_code FROM career_records WHERE status = 'active'",
                rs -> {
                    unitGroup.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
                });
        List<InterestRanking.FacetOrder> facets = facetOrders(interestFacets.texts(userId));
        List<InterestRanking.Listed> chosen = InterestRanking.choose(scores, occupationInterests.all(), unitGroup,
                ranking.rules().topN(), ranking.rules().maxPerUnitGroup(), ranking.rules().poolSize(), facets);

        Map<String, Career> careers = activeCareers(chosen.stream().map(l -> new Ranked(l.careerId(), 0)).toList());
        StudentProfile profile = profiles.findByUserId(userId).orElse(null);
        List<String> ticked = profile == null ? List.of() : profile.getPersonalConstraints();
        List<InterestListView.Result> results = new ArrayList<>();
        for (InterestRanking.Listed listed : chosen) {
            Career career = careers.get(listed.careerId());
            if (career == null) {
                continue;
            }
            Map<String, Boolean> flags = Map.of("route_internship", career.routeInternship(), "route_exam", career.routeExam());
            results.add(new InterestListView.Result(results.size() + 1, career.careerId(), career.title(), career.industry(),
                    career.description(), skillsOf(career.requiredSkills()), career.entryRoutes(),
                    routeNotes.notesFor(ticked, flags, career.entryRoutes()),
                    InterestReason.of(scores, occupationInterests.of(career.careerId()), listed.facet())));
        }
        return new InterestListView(result.takenAt(), !facets.isEmpty(), List.copyOf(results));
    }

    /**
     * Each kept facet with every active career in order of closeness to it (Decision 95(d)). Empty when the student kept none or the
     * recommender does not answer: the list is then the pool's own order, and says nothing about the facets.
     */
    private List<InterestRanking.FacetOrder> facetOrders(List<String> facets) {
        List<InterestRanking.FacetOrder> orders = new ArrayList<>();
        try {
            for (String facet : facets) {
                orders.add(new InterestRanking.FacetOrder(facet, ranking.order(facet)));
            }
        } catch (UnavailableNowException e) {
            return List.of();
        }
        return orders;
    }

    /** The ranked careers' records, or an exception if any is not an active career or there is none: a ranking is shown whole or not. */
    private Map<String, Career> shownWhole(Ranking ranked) {
        Map<String, Career> careers = activeCareers(ranked.results());
        for (Ranked r : ranked.results()) {
            if (!careers.containsKey(r.careerId())) {
                // Not a career that is loaded and active: a ranking that cannot be shown whole is not shown or stored.
                throw new UnavailableNowException("the ranking named a career that is not active");
            }
        }
        if (ranked.results().isEmpty()) {
            throw new UnavailableNowException("the ranking was empty");
        }
        return careers;
    }

    private RecommendationView viewOf(Ranking ranked, Map<String, Career> careers, List<String> ticked) {
        List<RecommendationView.Result> results = new ArrayList<>();
        for (int i = 0; i < ranked.results().size(); i++) {
            Career career = careers.get(ranked.results().get(i).careerId());
            Map<String, Boolean> flags = Map.of("route_internship", career.routeInternship(),
                    "route_exam", career.routeExam());
            results.add(new RecommendationView.Result(i + 1, career.careerId(), career.title(), career.industry(),
                    career.description(), skillsOf(career.requiredSkills()), career.entryRoutes(),
                    routeNotes.notesFor(ticked, flags, career.entryRoutes())));
        }
        return new RecommendationView(List.copyOf(results));
    }

    private List<String> skillsOf(String requiredSkills) {
        List<String> skills = new ArrayList<>();
        for (String skill : requiredSkills.split(Pattern.quote(ranking.rules().skillSeparator()), -1)) {
            if (!skill.strip().isEmpty()) {
                skills.add(skill.strip());
            }
        }
        return List.copyOf(skills);
    }

    private Map<String, Career> activeCareers(List<Ranked> ranked) {
        Map<String, Career> careers = new HashMap<>();
        if (ranked.isEmpty()) {
            return careers;
        }
        String placeholders = String.join(", ", ranked.stream().map(r -> "?").toList());
        jdbc.query("SELECT career_id, title, industry, description, required_skills, entry_routes, route_internship, "
                + "route_exam FROM career_records WHERE status = 'active' AND career_id IN (" + placeholders + ")",
                rs -> {
                    careers.put(rs.getString("career_id"), new Career(rs.getString("career_id"),
                            rs.getString("title"), rs.getString("industry"), rs.getString("description"),
                            rs.getString("required_skills"), rs.getString("entry_routes"),
                            rs.getBoolean("route_internship"), rs.getBoolean("route_exam")));
                }, ranked.stream().map(Ranked::careerId).toArray());
        return careers;
    }

    /** One recommendation and its items, in rank order, with the version and configuration that produced them. */
    private void store(Long profileId, Ranking ranked) {
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            Long id = jdbc.queryForObject("INSERT INTO recommendations (student_profile_id, created_at, "
                    + "dataset_version, ranking_config) VALUES (?, ?, ?, ?) RETURNING recommendation_id", Long.class,
                    profileId, Timestamp.from(now), ranked.datasetVersion(), ranking.rules().rankingConfig());
            List<Object[]> items = new ArrayList<>();
            for (int i = 0; i < ranked.results().size(); i++) {
                Ranked r = ranked.results().get(i);
                items.add(new Object[] {id, r.careerId(), i + 1, r.similarity()});
            }
            jdbc.batchUpdate("INSERT INTO recommendation_items (recommendation_id, career_id, rank, similarity_score) "
                    + "VALUES (?, ?, ?, ?)", items);
        });
    }
}
