package com.careerguidance.backend.recommendation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.memory.MemoryStore.CareerMark;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.recommendation.CareerRanking.Ranking;
import com.careerguidance.backend.recommendation.CareerRanking.UnavailableNowException;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * FR-04 / UC-04 (specification Part 4; Decision 94): rank the active careers for the caller, attach route notes to the ranking that
 * comes back, store the result, and return the careers without their scores.
 *
 * <p><b>Two methods</b> ({@code app.recommender.method}). The sealed method (Decision 56) ranks the profile's text alone, as sealed. The
 * fused method, the default, merges three signals by reciprocal rank fusion ({@link FusedRanking}): the text match of everything the
 * student confirmed ({@link StudentQuery}), the interest check's correlation, and closeness to the careers they marked "Interested";
 * then the rules from memory take out what the student refused, Decision 78's cap keeps the list varied, and the "something different"
 * career is chosen. With {@code app.recommender.rerank} on, the model may re-order the first careers before the cap
 * ({@link ListReorder}; option 8).
 *
 * <p>The order of work matters. The profile is read, and found sufficient or not, before anything is sent anywhere. The ranking is
 * asked for with no database transaction open, because it is an HTTP call to another service. Route preferences and kept constraints
 * are used only after the ranking exists, and only to build notes: they are never sent to the recommender and never change its order
 * (Decision 46, kept by Decision 94 for constraints). What the student marked "Not for me", or a kept decision rules out, leaves the
 * list (Decision 94 option 5, superseding Decision 46's "never filter"). The result is stored in one transaction, only once every
 * career in it has been found among the active careers, so a ranking that cannot be shown whole is never stored.
 *
 * <p>Nothing here logs a profile, a memory item, a ranking or a preference (DR-04, DR-08).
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
    private final MemoryStore memory;
    private final ListReorder reorder;

    public RecommendationService(StudentProfileRepository profiles, CareerRanking ranking, RouteNotes routeNotes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, InterestResults interestResults,
            OccupationInterests occupationInterests, InterestFacets interestFacets, MemoryStore memory, ListReorder reorder) {
        this.profiles = profiles;
        this.ranking = ranking;
        this.routeNotes = routeNotes;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.interestResults = interestResults;
        this.occupationInterests = occupationInterests;
        this.interestFacets = interestFacets;
        this.memory = memory;
        this.reorder = reorder;
    }

    /** What the card needs from a career record, plus the two flags the notes are checked against. */
    private record Career(String careerId, String title, String industry, String description, String requiredSkills,
            String entryRoutes, boolean routeInternship, boolean routeExam, String knowledge, String tools, String activities) {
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
        if (ranking.method() == RecommenderProperties.Method.FUSED_V2) {
            return fused(userId, profile, history);
        }

        // The sealed method: three of the four attribute groups, and no route preference: the request has no field for one.
        Ranking ranked = ranking.rank(new ProfileAttributes(history.programme(), history.courses(),
                profile.getDeclaredSkills(), profile.getInterests()));

        Map<String, Career> careers = shownWhole(ranked);

        store(profile.getId(), ranked.datasetVersion(), ranked.results(), ranking.rules().rankingConfig());
        return viewOf(ranked, careers, profile.getPersonalConstraints());
    }

    // ---- the fused method (Decision 94) --------------------------------------------------------------------------------------------

    private RecommendationView fused(Long userId, StudentProfile profile, CourseHistory history) {
        RankingV2Rules rules = ranking.v2();
        // Kept items only, and none at all when memory is off; the facets are the profile's copy, so they count either way.
        List<Memory> kept = memory.usable(userId);
        List<InterestFacets.Facet> facets = interestFacets.list(userId);
        Map<String, String> titles = new HashMap<>();
        Map<String, String> unitGroup = new HashMap<>();
        Map<String, String> subMajor = new HashMap<>();
        jdbc.query("SELECT career_id, title, kesco_code FROM career_records WHERE status = 'active'", rs -> {
            titles.put(rs.getString("career_id"), rs.getString("title"));
            unitGroup.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
            subMajor.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 2));
        });

        Marks marks = marks(kept, titles);
        List<String> interested = marks.interested();
        List<String> notForMe = marks.notForMe();
        List<String> constraints = marks.constraints();
        Set<String> refused = marks.refused();

        // Decision 102(a): only a facet labelled "for" is text the careers are matched against; an against facet pushes careers down
        // below, and an unlabelled one is neutral.
        String query = StudentQuery.text(new StudentQuery.Confirmed(history.programme(), history.courses(),
                profile.getDeclaredSkills(), profile.getInterests(), profile.getAspiration(), kept,
                facets.stream().filter(InterestFacets.Facet::isFor).map(InterestFacets.Facet::content).toList()),
                rules.queryKinds(), rules.queryMaxChars());
        Ranking text = ranking.orderByQuery(query);
        List<String> interest = interestResults.find(userId)
                .map(result -> InterestRanking.pool(result.scores(), occupationInterests.all(), unitGroup, Integer.MAX_VALUE)
                        .stream().map(InterestRanking.PoolCareer::careerId).toList())
                .orElse(List.of());
        List<String> like = interested.isEmpty() ? List.of() : ranking.orderLike(interested);

        List<String> textOrder = text.results().stream().map(Ranked::careerId).toList();
        List<InterestRanking.AgainstOrder> against = againstOrders(facets);
        List<FusedRanking.Fused> order = FusedRanking.without(FusedRanking.demoted(
                FusedRanking.fuse(textOrder, interest, like, rules.fusionK()), against, textOrder, rules.fusionK()), refused);
        order = reorder.reorder(userId, order, rules.rerankPool(), query);

        List<Ranked> pool = order.stream().map(f -> new Ranked(f.careerId(), f.score())).toList();
        List<Ranked> chosen = ranking.rules().maxPerUnitGroup() <= 0
                ? pool.subList(0, Math.min(ranking.rules().topN(), pool.size()))
                : Diversity.select(pool, unitGroup, ranking.rules().topN(), ranking.rules().maxPerUnitGroup());
        Ranking ranked = new Ranking(text.datasetVersion(), chosen);
        List<String> listed = chosen.stream().map(Ranked::careerId).toList();
        String differentId = FusedRanking.different(interest, listed, refused, subMajor);

        Map<String, Career> careers = shownWhole(ranked);
        Map<String, Career> different = differentId == null ? Map.of() : activeCareers(List.of(new Ranked(differentId, 0)));
        store(profile.getId(), ranked.datasetVersion(), chosen, rules.config(ranking.rules(), reorder.on()));

        List<String> ticked = profile.getPersonalConstraints();
        List<RecommendationView.Result> results = new ArrayList<>();
        for (int i = 0; i < chosen.size(); i++) {
            Career career = careers.get(chosen.get(i).careerId());
            results.add(resultOf(i + 1, career, ticked, constraints, interested.contains(career.careerId())));
        }
        Career other = differentId == null ? null : different.get(differentId);
        RecommendationView.Result otherResult = other == null ? null
                : resultOf(results.size() + 1, other, ticked, constraints, interested.contains(other.careerId()));
        List<RecommendationView.SetAside> setAside = notForMe.stream()
                .map(id -> new RecommendationView.SetAside(id, titles.get(id))).toList();
        return new RecommendationView(List.copyOf(results), otherResult, setAside, memory.enabled(userId));
    }

    private RecommendationView.Result resultOf(int rank, Career career, List<String> ticked, List<String> constraints,
            boolean interested) {
        Map<String, Boolean> flags = Map.of("route_internship", career.routeInternship(), "route_exam", career.routeExam());
        List<String> notes = new ArrayList<>(routeNotes.notesFor(ticked, flags, career.entryRoutes()));
        notes.addAll(routeNotes.constraintNotes(constraints, ranking.v2().constraintNotes(), career.entryRoutes()));
        return new RecommendationView.Result(rank, career.careerId(), career.title(), career.industry(), career.description(),
                skillsOf(career.requiredSkills()), career.entryRoutes(), List.copyOf(notes), interested ? "interested" : null,
                skillsOf(career.knowledge()), skillsOf(career.tools()), skillsOf(career.activities()));
    }

    /** What the student's kept items say about careers: marks both ways, kept decisions and constraints, and every career refused. */
    private record Marks(List<String> interested, List<String> notForMe, List<String> constraints, Set<String> refused) {
    }

    private Marks marks(List<Memory> kept, Map<String, String> titles) {
        List<String> interested = new ArrayList<>();
        List<String> notForMe = new ArrayList<>();
        List<String> decisions = new ArrayList<>();
        List<String> constraints = new ArrayList<>();
        for (Memory item : kept) {
            var mark = CareerMark.from(item.topic());
            if (mark.isPresent() && item.kind() == Memory.Kind.DECISION) {
                String careerId = CareerMark.careerOf(item.topic());
                if (titles.containsKey(careerId)) {
                    (mark.get() == CareerMark.INTERESTED ? interested : notForMe).add(careerId);
                }
            } else if (item.kind() == Memory.Kind.DECISION && item.topic() == null) {
                decisions.add(item.content());
            } else if (item.kind() == Memory.Kind.CONSTRAINT) {
                constraints.add(item.content());
            }
        }
        Set<String> refused = new LinkedHashSet<>(notForMe);
        if (ranking.v2() != null) {
            refused.addAll(FusedRanking.ruledOut(decisions, titles, ranking.v2().ruledOutCue()));
        }
        // A career the student marked both ways keeps the later mark only (the store replaces one with the other); refused wins here.
        interested.removeAll(refused);
        return new Marks(interested, notForMe, constraints, Set.copyOf(refused));
    }

    /**
     * The careers the student set aside (Decision 102(j), N-2): marked "Not for me", or ruled out by a kept decision. They stay out
     * of every list, until the student presses "Show again". None when memory is off, since marks and decisions live there.
     */
    private Set<String> setAside(long userId) {
        Map<String, String> titles = new HashMap<>();
        jdbc.query("SELECT career_id, title FROM career_records WHERE status = 'active'",
                rs -> {
                    titles.put(rs.getString("career_id"), rs.getString("title"));
                });
        return marks(memory.usable(userId), titles).refused();
    }

    /** Each facet labelled "against" with every active career by closeness to it (Decision 102(a)); an unlabelled facet is not one. */
    private List<InterestRanking.AgainstOrder> againstOrders(List<InterestFacets.Facet> facets) {
        List<InterestRanking.AgainstOrder> orders = new ArrayList<>();
        for (InterestFacets.Facet facet : facets) {
            if (facet.isAgainst()) {
                orders.add(new InterestRanking.AgainstOrder(ranking.order(facet.content()), facet.label().weight()));
            }
        }
        return orders;
    }

    /**
     * Marks an active career "Interested" or "Not for me" for the caller, or clears the mark (Decision 94 option 5). The click is the
     * keep; it is a decision item in the student's memory, so it needs memory on.
     *
     * @param mark {@code interested}, {@code not-for-me}, or null to clear
     * @throws MarkRefusedException memory is off, the career is not active, or the mark is not one of the two
     */
    public void mark(Long userId, String careerId, String mark) {
        CareerMark as;
        if (mark == null) {
            as = null;
        } else if ("interested".equals(mark)) {
            as = CareerMark.INTERESTED;
        } else if ("not-for-me".equals(mark)) {
            as = CareerMark.NOT_FOR_ME;
        } else {
            throw new MarkRefusedException("A career can be marked interested or not-for-me.");
        }
        if (!memory.enabled(userId)) {
            throw new MarkRefusedException("Marking careers uses your memory, which is off. Switch it on in your Profile to mark careers.");
        }
        if (!memory.markCareer(userId, careerId, as)) {
            throw new MarkRefusedException("That career could not be marked.");
        }
    }

    // ---- the other two lists, unchanged by Decision 94 -----------------------------------------------------------------------------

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
        Ranking ranked = ranking.rankAspiration(note, setAside(userId));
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
        // Decision 102(j), N-2: a career the student set aside is not in the pool at all, so the pool fills from the next.
        unitGroup.keySet().removeAll(setAside(userId));
        List<InterestFacets.Facet> kept = interestFacets.list(userId);
        // Decision 102(a): a facet for orders the pool and can be the reason; one against pushes careers down; one unlabelled is neutral.
        List<InterestRanking.FacetOrder> facets = facetOrders(
                kept.stream().filter(InterestFacets.Facet::isFor).map(InterestFacets.Facet::content).toList());
        List<InterestRanking.AgainstOrder> against;
        try {
            against = againstOrders(kept);
        } catch (UnavailableNowException e) {
            against = List.of();
            facets = List.of();
        }
        List<InterestRanking.Listed> chosen = InterestRanking.choose(scores, occupationInterests.all(), unitGroup,
                ranking.rules().topN(), ranking.rules().maxPerUnitGroup(), ranking.rules().poolSize(), facets, against);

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
        return new InterestListView(result.takenAt(), !facets.isEmpty() || !against.isEmpty(), List.copyOf(results));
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
                    routeNotes.notesFor(ticked, flags, career.entryRoutes()), null, skillsOf(career.knowledge()),
                    skillsOf(career.tools()), skillsOf(career.activities())));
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
                + "route_exam, knowledge, tools, activities FROM career_records WHERE status = 'active' AND career_id IN ("
                + placeholders + ")",
                rs -> {
                    careers.put(rs.getString("career_id"), new Career(rs.getString("career_id"),
                            rs.getString("title"), rs.getString("industry"), rs.getString("description"),
                            rs.getString("required_skills"), rs.getString("entry_routes"),
                            rs.getBoolean("route_internship"), rs.getBoolean("route_exam"), rs.getString("knowledge"),
                            rs.getString("tools"), rs.getString("activities")));
                }, ranked.stream().map(Ranked::careerId).toArray());
        return careers;
    }

    /** One recommendation and its items, in rank order, with the version and configuration that produced them. */
    private void store(Long profileId, String datasetVersion, List<Ranked> results, String config) {
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            Long id = jdbc.queryForObject("INSERT INTO recommendations (student_profile_id, created_at, "
                    + "dataset_version, ranking_config) VALUES (?, ?, ?, ?) RETURNING recommendation_id", Long.class,
                    profileId, Timestamp.from(now), datasetVersion, config);
            List<Object[]> items = new ArrayList<>();
            for (int i = 0; i < results.size(); i++) {
                Ranked r = results.get(i);
                items.add(new Object[] {id, r.careerId(), i + 1, r.similarity()});
            }
            jdbc.batchUpdate("INSERT INTO recommendation_items (recommendation_id, career_id, rank, similarity_score) "
                    + "VALUES (?, ?, ?, ?)", items);
        });
    }
}
