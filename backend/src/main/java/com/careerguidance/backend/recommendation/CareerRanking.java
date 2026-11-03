package com.careerguidance.backend.recommendation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.recommendation.RecommenderClient.CareerText;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;
import com.careerguidance.backend.recommendation.RecommenderClient.RankRequest;
import com.careerguidance.backend.recommendation.RecommenderClient.RefreshRequest;
import com.careerguidance.backend.recommendation.RecommenderClient.StaleException;
import com.careerguidance.backend.recommendation.RecommenderClient.UnavailableException;

/**
 * Keeps the recommender holding the careers that are loaded, and asks it for rankings (FR-04; G-a E1; Decision 56,
 * R3). The database is the single run-time copy: the version the recommender must hold is the one
 * {@code career_records} carries, and only active careers are ever sent, so a retired career is never ranked.
 *
 * <p>The recommender keeps its vectors in memory, and Compose may restart it on its own. So besides the refreshes
 * at start-up and after an import, a ranking it refuses as stale triggers one refresh and one retry. Concurrent
 * requests that meet the same stale recommender share one refresh. Nothing here logs a profile or a result.
 */
public class CareerRanking {

    private static final Logger log = LoggerFactory.getLogger(CareerRanking.class);

    /** What a ranking produced, and against which dataset version. */
    public record Ranking(String datasetVersion, List<Ranked> results) {
    }

    /** No ranking can be produced now; nothing is stored (G-a point 4). */
    public static class UnavailableNowException extends RuntimeException {

        public UnavailableNowException(String reason) {
            super(reason);
        }
    }

    private final RecommenderClient client;
    private final JdbcTemplate jdbc;
    private final RecommenderRules rules;
    private final RecommenderProperties.Method method;
    private final RankingV2Rules v2;
    private final CareerDocuments documents;
    private final Object refreshLock = new Object();
    private long refreshes;

    /** The sealed method only (Decision 56): what the recommender holds is the sealed career text. */
    public CareerRanking(RecommenderClient client, JdbcTemplate jdbc, RecommenderRules rules) {
        this(client, jdbc, rules, RecommenderProperties.Method.SEALED_V1, null, null);
    }

    /**
     * @param method the main list's ranking; with {@code fused-v2} the recommender holds each career's whole text with the encoder's
     *        task labels (Decision 94 options 1 and 2), and every text ranked against it, the facets' and the note's included, is
     *        labelled as a query
     */
    public CareerRanking(RecommenderClient client, JdbcTemplate jdbc, RecommenderRules rules, RecommenderProperties.Method method,
            RankingV2Rules v2, CareerDocuments documents) {
        if (method != RecommenderProperties.Method.SEALED_V1 && (v2 == null || documents == null)) {
            throw new IllegalArgumentException("the fused and picture methods need the rules and the career documents");
        }
        this.client = client;
        this.jdbc = jdbc;
        this.rules = rules;
        this.method = method;
        this.v2 = v2;
        this.documents = documents;
    }

    public RecommenderRules rules() {
        return rules;
    }

    public RecommenderProperties.Method method() {
        return method;
    }

    /** The fused method's rules; null under the sealed method. */
    public RankingV2Rules v2() {
        return v2;
    }

    /** Sends the active careers to the recommender under the loaded version. Returns that version. */
    public String refresh() {
        synchronized (refreshLock) {
            String version = loadedVersion();
            // The picture method (Decision 102) matches what the student brings against the same whole career text as the fused one.
            boolean fused = method != RecommenderProperties.Method.SEALED_V1;
            List<CareerText> careers = jdbc.query("SELECT career_id, kesco_code, title, description, required_skills, "
                    + "related_fields, entry_routes FROM career_records WHERE status = 'active' ORDER BY career_id",
                    (rs, i) -> new CareerText(rs.getString("career_id"), rs.getString("title"),
                            rs.getString("description"), rs.getString("required_skills"),
                            rs.getString("related_fields"), fused ? documents.of(new CareerDocuments.Record(
                                    rs.getString("career_id"), rs.getString("kesco_code"), rs.getString("title"),
                                    rs.getString("description"), rs.getString("required_skills"), rs.getString("related_fields"),
                                    rs.getString("entry_routes"))) : null));
            if (version == null || careers.isEmpty()) {
                throw new UnavailableNowException("there are no active careers to rank");
            }
            client.refresh(fused
                    ? new RefreshRequest(version, rules.encoder(), rules.dimensions(), List.of("document"), rules.profileFields(),
                            careers, v2.documentPrefix(), v2.queryPrefix())
                    : new RefreshRequest(version, rules.encoder(), rules.dimensions(), rules.encodedFields(),
                            rules.profileFields(), careers));
            refreshes++;
            log.info("Recommender refreshed: {} careers, dataset {}", careers.size(), version);
            return version;
        }
    }

    /** Ranks the active careers against a profile; route preferences are not an input (Decision 46(a)). */
    public Ranking rank(ProfileAttributes profile) {
        return rank(version -> new RankRequest(version, rules.poolSize(), profile));
    }

    /** Ranks the active careers against the student's own words about what they enjoy (Decision 73). */
    public Ranking rankAspiration(String aspiration) {
        return rankAspiration(aspiration, java.util.Set.of());
    }

    /** As above, leaving out the careers named in {@code without} (the student's set-aside careers; Decision 102(j)) before the cut. */
    public Ranking rankAspiration(String aspiration, java.util.Set<String> without) {
        Ranking ranked = raw(version -> RankRequest.ofAspiration(version, rules.poolSize() + without.size(), aspiration));
        List<Ranked> kept = ranked.results().stream().filter(r -> !without.contains(r.careerId())).toList();
        return new Ranking(ranked.datasetVersion(), diversified(kept.subList(0, Math.min(rules.poolSize(), kept.size()))));
    }

    /**
     * Every active career in order of closeness to a short text the student kept (a facet of the interest check; Decision 95(d)),
     * nearest first, with no cap and no cut: the caller places the careers of its own list by it. The same encoder and the same
     * request as the note of Decision 73, so nothing new is sent to the recommender.
     */
    public List<String> order(String text) {
        int active = activeCount();
        return raw(version -> RankRequest.ofAspiration(version, Math.max(active, 1), text)).results().stream()
                .map(Ranked::careerId).toList();
    }

    /**
     * Every active career against the query composed from everything the student confirmed (Decision 94 option 3), nearest first,
     * with its similarity: the fused ranking's text signal.
     */
    public Ranking orderByQuery(String query) {
        int active = activeCount();
        return raw(version -> RankRequest.ofQuery(version, Math.max(active, 1), query));
    }

    /** Every active career by closeness to the careers named (those the student marked "Interested"; option 4), nearest first. */
    public List<String> orderLike(List<String> careerIds) {
        int active = activeCount();
        return raw(version -> RankRequest.ofLike(version, Math.max(active, 1), careerIds)).results().stream()
                .map(Ranked::careerId).toList();
    }

    private Ranking rank(Function<String, RankRequest> asRequest) {
        Ranking ranked = raw(asRequest);
        return new Ranking(ranked.datasetVersion(), diversified(ranked.results()));
    }

    /** The recommender's order, as it answered; a stale recommender is refreshed once and asked again. */
    private Ranking raw(Function<String, RankRequest> asRequest) {
        String version = loadedVersion();
        if (version == null || activeCount() == 0) {
            throw new UnavailableNowException("there are no active careers to rank");
        }
        RankRequest request = asRequest.apply(version);
        // Read before asking: a refresh another request makes after this point is the one this request waits for.
        long seen = refreshCount();
        try {
            try {
                return new Ranking(version, client.rank(request));
            } catch (StaleException stale) {
                refreshUnlessSomeoneJustDid(seen);
                return new Ranking(version, client.rank(request));
            }
        } catch (StaleException | UnavailableException e) {
            log.warn("Recommendations unavailable: {}", e.getMessage());
            throw new UnavailableNowException(e.getMessage());
        }
    }

    /** Decision 78: the recommender's order, kept to at most {@code maxPerUnitGroup} careers of one unit group, cut to top_n. */
    private List<Ranked> diversified(List<Ranked> pool) {
        if (rules.maxPerUnitGroup() <= 0) {
            return pool.subList(0, Math.min(rules.topN(), pool.size()));
        }
        Map<String, String> unitGroup = new HashMap<>();
        jdbc.query("SELECT career_id, kesco_code FROM career_records WHERE status = 'active'",
                rs -> {
                    unitGroup.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
                });
        return Diversity.select(pool, unitGroup, rules.topN(), rules.maxPerUnitGroup());
    }

    private void refreshUnlessSomeoneJustDid(long seen) {
        synchronized (refreshLock) {
            if (refreshes == seen) {
                refresh();
            }
        }
    }

    private long refreshCount() {
        synchronized (refreshLock) {
            return refreshes;
        }
    }

    private String loadedVersion() {
        List<String> versions = jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class);
        return versions.size() == 1 ? versions.get(0) : null;
    }

    private int activeCount() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'active'", Integer.class);
        return n == null ? 0 : n;
    }
}
