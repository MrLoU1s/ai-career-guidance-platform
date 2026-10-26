package com.careerguidance.backend.websearch;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.llm.OutboundRedactor;

/**
 * The assistant's web search (v2 plan 6.6; Decision 92(g)), in two passes: the trusted sites of {@code web-sources.json} first,
 * and only if that finds nothing usable, one search of the open web. Before anything is sent the query is masked like every
 * text that leaves the server (v2 plan 6.3), and the daily budgets are checked: the student's, then the platform's. Every search
 * sent is a {@code web_search_usage} row, with no query text. A search that cannot be made is not an error for the turn: the
 * outcome says why, in words the model is given, so it can answer from the knowledge base or say it found nothing.
 */
public class WebSearchService {

    private static final Logger log = LoggerFactory.getLogger(WebSearchService.class);

    /** What the model is told when it may not search, by reason; never anything about another student. */
    public static final String NOT_CONFIGURED = "Web search is not available on this platform.";
    public static final String TURN_LIMIT = "No more web searches are allowed for this message.";
    public static final String STUDENT_BUDGET = "This student's web searches for today are used up.";
    public static final String PLATFORM_BUDGET = "The platform's web searches for today are used up.";
    public static final String UNAVAILABLE = "The web search did not answer.";

    /** One page found, with the name of its site and whether the site is a trusted one. */
    public record Found(String url, String title, String site, String extract, boolean trusted) {
    }

    /**
     * @param results the pages found, trusted ones first when the first pass found any
     * @param searchesSent how many searches went to the service (0, 1 or 2)
     * @param refusal why nothing was searched, or why the search stopped, in the model's words; null when it ran
     */
    public record Outcome(List<Found> results, int searchesSent, String refusal) {
    }

    private final WebSearch web;
    private final WebSources sources;
    private final WebSearchProperties settings;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public WebSearchService(WebSearch web, WebSources sources, WebSearchProperties settings, JdbcTemplate jdbc, Clock clock) {
        this.web = web;
        this.sources = sources;
        this.settings = settings;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public WebSearchProperties settings() {
        return settings;
    }

    /**
     * @param userId the student the turn is for, from the token
     * @param query the model's query, masked here before it is sent
     * @param allowed how many searches this turn may still send
     */
    public Outcome search(long userId, String query, int allowed) {
        if (!settings.configured()) {
            return new Outcome(List.of(), 0, NOT_CONFIGURED);
        }
        if (allowed < 1) {
            return new Outcome(List.of(), 0, TURN_LIMIT);
        }
        String masked = OutboundRedactor.redact(query == null ? "" : query.strip());
        if (masked.length() > 400) {
            masked = masked.substring(0, 400);
        }
        int sent = 0;
        String refusal = admit(userId);
        if (refusal != null) {
            return new Outcome(List.of(), 0, refusal);
        }
        List<Found> found;
        try {
            found = found(web.search(masked, sources.domains(), settings.maxResults()));
            sent++;
            record(userId, "trusted", found.size());
            if (!found.isEmpty() || allowed < 2) {
                return new Outcome(found, sent, null);
            }
            refusal = admit(userId);
            if (refusal != null) {
                return new Outcome(found, sent, refusal);
            }
            found = found(web.search(masked, List.of(), settings.maxResults()));
            sent++;
            record(userId, "open", found.size());
            return new Outcome(found, sent, null);
        } catch (WebSearchUnavailableException e) {
            log.warn("Web search unavailable: {}", e.getMessage());
            return new Outcome(List.of(), sent, UNAVAILABLE);
        }
    }

    private List<Found> found(List<WebSearch.Result> results) {
        List<Found> found = new ArrayList<>();
        for (WebSearch.Result result : results) {
            String url = result.url();
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                continue;
            }
            String extract = result.content();
            if (extract.length() > settings.maxExtractChars()) {
                extract = extract.substring(0, settings.maxExtractChars()).strip() + " …";
            }
            found.add(new Found(url, result.title().isBlank() ? sources.siteName(url) : result.title(), sources.siteName(url),
                    extract, sources.trusted(url)));
        }
        return found;
    }

    /** Null when one more search may be sent for this student today; otherwise why not. */
    private String admit(long userId) {
        LocalDate day = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        Integer platform = jdbc.queryForObject("SELECT count(*) FROM web_search_usage WHERE day = ?", Integer.class, day);
        if (platform != null && platform >= settings.globalDaily()) {
            log.warn("The platform's daily web-search budget is used up");
            return PLATFORM_BUDGET;
        }
        Integer student = jdbc.queryForObject("SELECT count(*) FROM web_search_usage WHERE day = ? AND user_id = ?",
                Integer.class, day, userId);
        return student != null && student >= settings.perStudentDaily() ? STUDENT_BUDGET : null;
    }

    private void record(long userId, String pass, int results) {
        try {
            jdbc.update("INSERT INTO web_search_usage (day, user_id, pass, results, credits) VALUES (?, ?, ?, ?, 1)",
                    LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC), userId, pass, results);
        } catch (RuntimeException e) {
            log.warn("A web search could not be recorded: {}", e.getClass().getSimpleName());
        }
    }
}
