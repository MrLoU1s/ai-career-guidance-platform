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

import org.springframework.context.ApplicationEventPublisher;

import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestChecks;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.memory.MemoryStore.CareerMark;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.picture.PictureReader;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.picture.WorkKinds;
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
 * <p><b>Three methods</b> ({@code app.recommender.method}). The picture method, the default since Sprint 6B (Decision 102, R-4 and R-7),
 * scores every active career from the student's picture and each career's, in the same kinds of work ({@link PictureScorer}): the
 * work they want, with what they bring (programme, courses, skills and the facts read from their words, matched as text) counting
 * beside it at {@link PictureScorer#BRING_WEIGHT} (Decision 141); it lists from whatever is known and says what would make the list
 * better (N-1). The sealed method (Decision 56)
 * ranks the profile's text alone, as sealed. The fused method (Decision 94) merges three signals by reciprocal rank fusion ({@link FusedRanking}): the text match of everything the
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
    private final InterestChecks interestChecks;
    private final OccupationInterests occupationInterests;
    private final InterestFacets interestFacets;
    private final MemoryStore memory;
    private final ListReorder reorder;
    private final StudentPicture picture;
    private final CareerPictures careerPictures;
    private final ApplicationEventPublisher events;

    public RecommendationService(StudentProfileRepository profiles, CareerRanking ranking, RouteNotes routeNotes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, InterestResults interestResults, InterestChecks interestChecks,
            OccupationInterests occupationInterests, InterestFacets interestFacets, MemoryStore memory, ListReorder reorder,
            StudentPicture picture, CareerPictures careerPictures, ApplicationEventPublisher events) {
        this.profiles = profiles;
        this.ranking = ranking;
        this.routeNotes = routeNotes;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.interestResults = interestResults;
        this.interestChecks = interestChecks;
        this.occupationInterests = occupationInterests;
        this.interestFacets = interestFacets;
        this.memory = memory;
        this.reorder = reorder;
        this.picture = picture;
        this.careerPictures = careerPictures;
        this.events = events;
    }

    private boolean byPicture() {
        return ranking.method() == RecommenderProperties.Method.PICTURE_V3;
    }

    /** The student's picture now, queueing what is not yet read so the next visit has it (Decision 102(c)). */
    private StudentPicture.Picture pictureOf(long userId) {
        StudentPicture.Picture now = picture.current(userId);
        if (!now.unread().isEmpty()) {
            events.publishEvent(new PictureReader.Changed(userId));
        }
        return now;
    }

    /** What the card needs from a career record, plus the two flags the notes are checked against. */
    private record Career(String careerId, String title, String industry, String description, String requiredSkills,
            String entryRoutes, boolean routeInternship, boolean routeExam, String knowledge, String tools, String activities,
            String kescoCode) {
    }

    /** The field a career's KeSCO code places it in (Decision 147), by rule; null for a code no field names. */
    private String fieldOf(Career career) {
        return careerPictures.strands().fieldOfCode(career.kescoCode());
    }

    /**
     * @throws ProfileInsufficientException the profile has no programme or no declared skill
     * @throws UnavailableNowException no ranking can be produced, or it cannot be shown whole; nothing was stored
     */
    public RecommendationView recommend(Long userId) {
        if (byPicture()) {
            return pictureList(userId);
        }
        StudentProfile profile = profiles.findByUserId(userId).orElseThrow(ProfileInsufficientException::new);
        CourseHistory history = profile.getCourseHistory();
        // Decision 136: the skills FR-04 ranks from are the record's skill entries
        List<String> skills = profiles.skillsOf(userId);
        if (history.programme() == null || history.programme().isBlank() || skills.isEmpty()) {
            throw new ProfileInsufficientException();
        }
        if (ranking.method() == RecommenderProperties.Method.FUSED_V2) {
            return fused(userId, profile, history, skills);
        }

        // The sealed method: three of the four attribute groups, and no route preference: the request has no field for one.
        Ranking ranked = ranking.rank(new ProfileAttributes(history.programme(), history.courses(),
                skills, profile.getInterests()));

        Map<String, Career> careers = shownWhole(ranked);

        store(profile.getId(), userId, ranked.datasetVersion(), ranked.results(), ranking.rules().rankingConfig());
        return viewOf(ranked, careers, profile.getPersonalConstraints());
    }

    // ---- the fused method (Decision 94) --------------------------------------------------------------------------------------------

    private RecommendationView fused(Long userId, StudentProfile profile, CourseHistory history, List<String> skills) {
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

        Marks marks = marks(kept, titles, picture.current(userId));
        List<String> interested = marks.interested();
        List<String> notForMe = marks.notForMe();
        List<RouteNotes.Said> constraints = marks.constraints();
        Set<String> refused = marks.refused();

        // Decision 102(a): only a facet labelled "for" is text the careers are matched against; an against facet pushes careers down
        // below, and an unlabelled one is neutral.
        String query = StudentQuery.text(new StudentQuery.Confirmed(history.programme(), history.courses(),
                skills, profile.getInterests(), profile.getAspiration(), kept,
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
        store(profile.getId(), userId, ranked.datasetVersion(), chosen, rules.config(ranking.rules(), reorder.on()));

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

    private RecommendationView.Result resultOf(int rank, Career career, List<String> ticked, List<RouteNotes.Said> constraints,
            boolean interested) {
        return resultOf(rank, career, ticked, constraints, interested, List.of());
    }

    /** As above, with the kinds of work the career shares with what the student wants (Decision 142), under the picture method. */
    private RecommendationView.Result resultOf(int rank, Career career, List<String> ticked, List<RouteNotes.Said> constraints,
            boolean interested, List<String> reasons) {
        Map<String, Boolean> flags = Map.of("route_internship", career.routeInternship(), "route_exam", career.routeExam());
        List<String> notes = new ArrayList<>(routeNotes.notesFor(ticked, flags, career.entryRoutes()));
        notes.addAll(routeNotes.constraintNotes(constraints, ranking.v2().constraintNotes(), career.entryRoutes()));
        return new RecommendationView.Result(rank, career.careerId(), career.title(), career.industry(), career.description(),
                skillsOf(career.requiredSkills()), career.entryRoutes(), List.copyOf(notes), interested ? "interested" : null,
                skillsOf(career.knowledge()), skillsOf(career.tools()), skillsOf(career.activities()), reasons, fieldOf(career));
    }

    /**
     * What a career shares with what the student wants, as labels (Decision 142): at most two, by the scorer's rule. A strand the career
     * carries and the student wants comes first (Decision 146: "AI and data, within computing"), then the kinds of work.
     */
    private List<String> reasonsFor(Known known, String careerId) {
        double[] career = careerPictures.all().get(careerId);
        if (career == null || (!known.wants() && !known.strands().any())) {
            return List.of();
        }
        List<String> reasons = new ArrayList<>(PictureScorer.matchingStrands(known.strands(), careerId, careerPictures.strands(), 1)
                .stream().map(s -> careerPictures.strands().labelWithField(s.id())).toList());
        PictureScorer.matching(known.weights(), career, careerPictures.kinds(), 2 - reasons.size()).forEach(k -> reasons.add(k.label()));
        return List.copyOf(reasons);
    }

    /**
     * What the student's kept items say about careers: marks both ways, the limits their kept constraints state, and every career
     * refused (marked Not for me, or ruled out by a kept decision).
     */
    private record Marks(List<String> interested, List<String> notForMe, List<RouteNotes.Said> constraints, Set<String> refused) {
    }

    /**
     * The careers a kept decision rules out and the limits a kept constraint states are fields of the student's picture, read by the
     * model or shown on the keep card (Decision 102(c), N-3); no word list is matched on the student's words.
     */
    private Marks marks(List<Memory> kept, Map<String, String> titles, StudentPicture.Picture pic) {
        List<String> interested = new ArrayList<>();
        List<String> notForMe = new ArrayList<>();
        Map<String, List<String>> limits = new HashMap<>();
        for (StudentPicture.Entry e : pic.of(StudentPicture.Type.CONSTRAINT)) {
            limits.computeIfAbsent(e.sourceRef(), r -> new ArrayList<>()).add(e.value());
        }
        List<RouteNotes.Said> constraints = new ArrayList<>();
        for (Memory item : kept) {
            var mark = CareerMark.from(item.topic());
            if (mark.isPresent() && item.kind() == Memory.Kind.DECISION) {
                String careerId = CareerMark.careerOf(item.topic());
                if (titles.containsKey(careerId)) {
                    (mark.get() == CareerMark.INTERESTED ? interested : notForMe).add(careerId);
                }
            } else if (item.kind() == Memory.Kind.CONSTRAINT && item.topic() == null) {
                List<String> named = limits.get(Long.toString(item.id()));
                if (named != null) {
                    constraints.add(new RouteNotes.Said(item.content(), List.copyOf(named)));
                }
            }
        }
        Set<String> refused = new LinkedHashSet<>(notForMe);
        picture.ruledOut(pic).stream().filter(titles::containsKey).forEach(refused::add);
        // A career the student marked both ways keeps the later mark only (the store replaces one with the other); refused wins here.
        interested.removeAll(refused);
        return new Marks(interested, notForMe, constraints, Set.copyOf(refused));
    }

    /**
     * The careers the student set aside (Decision 102(j), N-2): marked "Not for me", or ruled out by a kept decision. They stay out
     * of every list, until the student presses "Show again". None when memory is off, since marks and decisions live there.
     */
    public Set<String> setAside(long userId) {
        Map<String, String> titles = new HashMap<>();
        jdbc.query("SELECT career_id, title FROM career_records WHERE status = 'active'",
                rs -> {
                    titles.put(rs.getString("career_id"), rs.getString("title"));
                });
        return marks(memory.usable(userId), titles, picture.current(userId)).refused();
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

    // ---- the picture method (Decision 102, R-4, R-7, N-1, N-5, N-9) -----------------------------------------------------------------

    /** What the scorer read for one student: their picture, its weights, what they bring as text, and the careers set aside. */
    private record Known(StudentProfile profile, List<String> skills, StudentPicture.Picture picture, PictureScorer.Weights weights, String bring,
            Marks marks, Map<String, String> titles, PictureScorer.StrandWeights strands) {

        boolean wants() {
            return weights.any();
        }
    }

    /** Each career's strand term (Decision 146): the student's strand entries reorder the careers within their field, nothing else. */
    private Map<String, Double> strandTerms(Known known) {
        return PictureScorer.strandTerms(known.strands(), careerPictures.strands(), careerPictures.fields(), careerPictures.all().keySet());
    }

    private Known known(long userId) {
        StudentProfile profile = profiles.findByUserId(userId).orElse(null);
        StudentPicture.Picture pic = pictureOf(userId);
        Map<String, String> titles = new HashMap<>();
        jdbc.query("SELECT career_id, title FROM career_records WHERE status = 'active'",
                rs -> {
                    titles.put(rs.getString("career_id"), rs.getString("title"));
                });
        Marks marks = marks(memory.usable(userId), titles, pic);
        List<String> skills = profiles.skillsOf(userId);
        return new Known(profile, skills, pic, PictureScorer.weights(pic.work(), careerPictures.kinds()), bringText(profile, skills, pic),
                marks, titles, PictureScorer.strandWeights(pic.strands(), careerPictures.strands()));
    }

    /**
     * What the student brings, as the text matched against each career (N-5): the programme, the courses, the declared skills and the
     * facts read from their own words (N-4). No sentence the student wrote is matched as it is: their note, interests and kept items
     * reach this only as the facts the model read from them.
     */
    String bringText(StudentProfile profile, List<String> skills, StudentPicture.Picture pic) {
        List<String> parts = new ArrayList<>();
        if (profile != null) {
            if (!skills.isEmpty()) {
                parts.add("Skills: " + String.join("; ", skills) + ".");
            }
            List<String> facts = pic.of(StudentPicture.Type.FACT).stream().map(StudentPicture.Entry::value).toList();
            if (!facts.isEmpty()) {
                parts.add("What I bring: " + String.join("; ", facts) + ".");
            }
            List<String> courses = profile.getCourseHistory().courses();
            if (courses != null && !courses.isEmpty()) {
                parts.add("Courses: " + String.join("; ", courses) + ".");
            }
            String programme = profile.getCourseHistory().programme();
            if (programme != null && !programme.isBlank()) {
                parts.add("Programme: " + programme.strip() + ".");
            }
        } else {
            List<String> facts = pic.of(StudentPicture.Type.FACT).stream().map(StudentPicture.Entry::value).toList();
            if (!facts.isEmpty()) {
                parts.add("What I bring: " + String.join("; ", facts) + ".");
            }
        }
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (ranking.v2() != null && text.length() + part.length() + 1 > ranking.v2().queryMaxChars()) {
                break;
            }
            text.append(text.isEmpty() ? "" : " ").append(part);
        }
        return text.toString();
    }

    /** Each career's closeness to what the student brings, or none; with nothing they want, the text match is the whole list. */
    private Map<String, Double> bring(Known known) {
        if (known.bring().isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Double> close = new HashMap<>();
            ranking.orderByQuery(known.bring()).results().forEach(r -> close.put(r.careerId(), r.similarity()));
            return close;
        } catch (UnavailableNowException e) {
            if (!known.wants()) {
                throw e;
            }
            // What the student wants still orders the list without the text match's share (Decision 141).
            return Map.of();
        }
    }

    /** The one line saying what would make the list better (N-1), or null when it was made from both halves. */
    private static String improve(Known known) {
        boolean bringsNothing = known.profile() == null || known.skills().isEmpty()
                || known.profile().getCourseHistory().programme() == null || known.profile().getCourseHistory().programme().isBlank();
        if (!known.picture().wantsSomething()) {
            return "This list comes from your profile alone. Taking the interest check, or saying on your profile what work you "
                    + "enjoy, would make it fit what you want.";
        }
        if (bringsNothing) {
            return "This list comes from the work you said you want. Adding your programme and skills to your profile would help "
                    + "it weigh what you already bring.";
        }
        return null;
    }

    /** The main list by the picture method (R-4, R-7): the work wanted, what they bring within it, set-aside careers out. */
    private RecommendationView pictureList(long userId) {
        Known known = known(userId);
        if (!known.picture().wantsSomething() && known.bring().isBlank()) {
            throw new ProfileInsufficientException(ProfileInsufficientException.NOTHING_KNOWN);
        }
        Map<String, String> unitGroup = new HashMap<>();
        Map<String, String> subMajor = new HashMap<>();
        jdbc.query("SELECT career_id, kesco_code FROM career_records WHERE status = 'active'", rs -> {
            unitGroup.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
            subMajor.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 2));
        });
        Set<String> refused = known.marks().refused();
        List<PictureScorer.Scored> order = PictureScorer.rank(known.weights(), careerPictures.all(), bring(known), refused,
                strandTerms(known));
        if (order.isEmpty()) {
            throw new UnavailableNowException("no career has a picture");
        }
        List<Ranked> pool = order.stream().map(s -> new Ranked(s.careerId(), s.score())).toList();
        List<Ranked> chosen = ranking.rules().maxPerUnitGroup() <= 0
                ? pool.subList(0, Math.min(ranking.rules().topN(), pool.size()))
                : Diversity.select(pool, unitGroup, ranking.rules().topN(), ranking.rules().maxPerUnitGroup());
        List<String> listed = chosen.stream().map(Ranked::careerId).toList();
        // A different direction (R-7): the best-scoring career from an area of work the list does not show.
        String differentId = FusedRanking.different(order.stream().map(PictureScorer.Scored::careerId).toList(), listed, refused,
                subMajor);
        String version = versionOfData();
        Ranking ranked = new Ranking(version, chosen);
        Map<String, Career> careers = shownWhole(ranked);
        Map<String, Career> different = differentId == null ? Map.of() : activeCareers(List.of(new Ranked(differentId, 0)));
        StudentProfile profile = known.profile();
        store(profile == null ? null : profile.getId(), userId, version, chosen, pictureConfig(known.picture().version()));

        List<String> ticked = profile == null ? List.of() : profile.getPersonalConstraints();
        List<String> interested = known.marks().interested();
        List<RouteNotes.Said> constraints = known.marks().constraints();
        List<RecommendationView.Result> results = new ArrayList<>();
        for (int i = 0; i < chosen.size(); i++) {
            Career career = careers.get(chosen.get(i).careerId());
            results.add(resultOf(i + 1, career, ticked, constraints, interested.contains(career.careerId()),
                    reasonsFor(known, career.careerId())));
        }
        Career other = differentId == null ? null : different.get(differentId);
        RecommendationView.Result otherResult = other == null ? null
                : resultOf(results.size() + 1, other, ticked, constraints, interested.contains(other.careerId()),
                        reasonsFor(known, other.careerId()));
        List<RecommendationView.SetAside> setAside = known.marks().notForMe().stream()
                .map(id -> new RecommendationView.SetAside(id, known.titles().get(id))).toList();
        return new RecommendationView(List.copyOf(results), otherResult, setAside, memory.enabled(userId), improve(known));
    }

    /**
     * One active career as the card shows it, for the caller (Decision 148): its record, the route notes the caller's ticked ways in and
     * kept limits add, their mark on it, and under the picture method the kinds of work it shares with what they want. Nothing is ranked
     * or stored, and no model is called; a direct visit to a career's detail and a direction's nearest careers read it.
     *
     * @throws CareerNotListedException the career is not an active career
     */
    public RecommendationView.CareerDetail career(long userId, String careerId) {
        Career career = activeCareers(List.of(new Ranked(careerId, 0))).get(careerId);
        if (career == null) {
            throw new CareerNotListedException();
        }
        StudentProfile profile = profiles.findByUserId(userId).orElse(null);
        List<String> ticked = profile == null ? List.of() : profile.getPersonalConstraints();
        boolean marking = memory.enabled(userId);
        if (!byPicture()) {
            return new RecommendationView.CareerDetail(resultOf(0, career, ticked, List.of(), false), marking);
        }
        Known known = known(userId);
        return new RecommendationView.CareerDetail(resultOf(0, career, ticked, known.marks().constraints(),
                known.marks().interested().contains(careerId), reasonsFor(known, careerId)), marking);
    }

    /** What is stored with a picture list: the method, the scorer's one constant, and the picture's version (N-9). */
    private String pictureConfig(String pictureVersion) {
        return "{\"method\":\"picture-v3\",\"kinds\":" + careerPictures.kinds().size() + ",\"strand_weight\":"
                + PictureScorer.STRAND_WEIGHT + ",\"bring_weight\":"
                + PictureScorer.BRING_WEIGHT + ",\"top_n\":" + ranking.rules().topN() + ",\"max_per_unit_group\":"
                + ranking.rules().maxPerUnitGroup() + ",\"picture_version\":\"" + pictureVersion + "\"}";
    }

    /** The titles of the caller's latest stored list, best first; empty when they have none (Decision 142 writes beside it). */
    public List<String> lastListedTitles(long userId) {
        return jdbc.queryForList("SELECT c.title FROM recommendation_items i"
                + " JOIN recommendations r ON r.recommendation_id = i.recommendation_id"
                + " JOIN career_records c ON c.career_id = i.career_id"
                + " WHERE r.user_id = ? AND r.recommendation_id = (SELECT max(r2.recommendation_id) FROM recommendations r2"
                + " WHERE r2.user_id = ?) ORDER BY i.rank", String.class, userId, userId);
    }

    private String versionOfData() {
        List<String> versions = jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class);
        if (versions.size() != 1) {
            throw new UnavailableNowException("there are no active careers to rank");
        }
        return versions.get(0);
    }

    /**
     * "Careers linked to your interests" by the picture method (R-7): the work the student wants alone, scored over every active career
     * (the profile's part of the picture included), set-aside careers out, Decision 78's cap, each with the kinds of work it matched as
     * its reason. No profile is needed.
     */
    private InterestListView pictureInterestList(long userId) {
        Known known = known(userId);
        if (!known.picture().wantsSomething()) {
            throw new InterestResultMissingException(InterestResultMissingException.NO_WORK_WANTED);
        }
        Map<String, String> unitGroup = new HashMap<>();
        jdbc.query("SELECT career_id, kesco_code FROM career_records WHERE status = 'active'",
                rs -> {
                    unitGroup.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
                });
        Map<String, double[]> pictures = careerPictures.all();
        List<PictureScorer.Scored> order = PictureScorer.rank(known.weights(), pictures, Map.of(), known.marks().refused(),
                strandTerms(known));
        List<Ranked> pool = order.stream().map(s -> new Ranked(s.careerId(), s.score())).toList();
        List<Ranked> chosen = ranking.rules().maxPerUnitGroup() <= 0
                ? pool.subList(0, Math.min(ranking.rules().topN(), pool.size()))
                : Diversity.select(pool, unitGroup, ranking.rules().topN(), ranking.rules().maxPerUnitGroup());
        Map<String, Career> careers = activeCareers(chosen);
        List<String> ticked = known.profile() == null ? List.of() : known.profile().getPersonalConstraints();
        WorkKinds kinds = careerPictures.kinds();
        List<InterestListView.Result> results = new ArrayList<>();
        for (Ranked listed : chosen) {
            Career career = careers.get(listed.careerId());
            if (career == null) {
                continue;
            }
            Map<String, Boolean> flags = Map.of("route_internship", career.routeInternship(), "route_exam", career.routeExam());
            results.add(new InterestListView.Result(results.size() + 1, career.careerId(), career.title(), career.industry(),
                    career.description(), skillsOf(career.requiredSkills()), career.entryRoutes(),
                    routeNotes.notesFor(ticked, flags, career.entryRoutes()),
                    InterestReason.ofKinds(PictureScorer.matching(known.weights(), pictures.get(career.careerId()), kinds, 2),
                            PictureScorer.matchingStrands(known.strands(), career.careerId(), careerPictures.strands(), 1).stream()
                                    .map(s -> careerPictures.strands().labelWithField(s.id())).toList()),
                    fieldOf(career)));
        }
        // the subtitle says the list took in what the student kept only when a kept line is in the picture, not the check's totals
        boolean fromKeptLines = known.picture().work().stream().anyMatch(e -> e.source() == StudentPicture.Source.FACET);
        return new InterestListView(interestChecks.summary(userId).map(InterestChecks.Summary::takenAt).orElse(null), fromKeptLines,
                List.copyOf(results));
    }

    /**
     * "Careers close to what you said you enjoy" by the picture method: the kinds of work the model read from the note (N-4: the
     * note is never matched as raw words), scored alone, set-aside careers out. Refused, as before, when there is no note, and while
     * the note has not been read into any kind of work yet.
     */
    private RecommendationView pictureNoteList(long userId) {
        StudentProfile profile = profiles.findByUserId(userId).orElseThrow(AspirationMissingException::new);
        if (profile.getAspiration() == null || profile.getAspiration().isBlank()) {
            throw new AspirationMissingException();
        }
        Known known = known(userId);
        List<StudentPicture.Entry> fromNote = known.picture().work().stream()
                .filter(e -> e.source() == StudentPicture.Source.NOTE).toList();
        PictureScorer.Weights weights = PictureScorer.weights(fromNote, careerPictures.kinds());
        if (weights.wanted() <= 0) {
            throw new AspirationMissingException();
        }
        Map<String, String> unitGroup = new HashMap<>();
        jdbc.query("SELECT career_id, kesco_code FROM career_records WHERE status = 'active'",
                rs -> {
                    unitGroup.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
                });
        List<Ranked> pool = PictureScorer.rank(weights, careerPictures.all(), Map.of(), known.marks().refused()).stream()
                .map(s -> new Ranked(s.careerId(), s.score())).toList();
        List<Ranked> chosen = ranking.rules().maxPerUnitGroup() <= 0
                ? pool.subList(0, Math.min(ranking.rules().topN(), pool.size()))
                : Diversity.select(pool, unitGroup, ranking.rules().topN(), ranking.rules().maxPerUnitGroup());
        Ranking ranked = new Ranking(versionOfData(), chosen);
        return viewOf(ranked, shownWhole(ranked), profile.getPersonalConstraints());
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
        if (byPicture()) {
            return pictureNoteList(userId);
        }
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
        if (byPicture()) {
            return pictureInterestList(userId);
        }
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
                    InterestReason.of(scores, occupationInterests.of(career.careerId()), listed.facet()), fieldOf(career)));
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
                    skillsOf(career.tools()), skillsOf(career.activities()), List.of(), fieldOf(career)));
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
                + "route_exam, knowledge, tools, activities, kesco_code FROM career_records WHERE status = 'active' AND career_id IN ("
                + placeholders + ")",
                rs -> {
                    careers.put(rs.getString("career_id"), new Career(rs.getString("career_id"),
                            rs.getString("title"), rs.getString("industry"), rs.getString("description"),
                            rs.getString("required_skills"), rs.getString("entry_routes"),
                            rs.getBoolean("route_internship"), rs.getBoolean("route_exam"), rs.getString("knowledge"),
                            rs.getString("tools"), rs.getString("activities"), rs.getString("kesco_code")));
                }, ranked.stream().map(Ranked::careerId).toArray());
        return careers;
    }

    /**
     * One recommendation and its items, in rank order, with the version and configuration that produced them, and under the picture
     * method the version of the picture it came from (N-9): a list is made afresh on every visit, so it is rebuilt whenever that changed.
     */
    private void store(Long profileId, long userId, String datasetVersion, List<Ranked> results, String config) {
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            Long id = jdbc.queryForObject("INSERT INTO recommendations (student_profile_id, user_id, created_at, "
                    + "dataset_version, ranking_config) VALUES (?, ?, ?, ?, ?) RETURNING recommendation_id", Long.class,
                    profileId, userId, Timestamp.from(now), datasetVersion, config);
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
