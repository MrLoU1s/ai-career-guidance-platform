package com.careerguidance.backend.websearch;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Web search beyond the knowledge base (v2 plan 6.6; Decision 92(g)): Tavily's search API, called by the backend over REST.
 *
 * @param baseUrl the service's root, without {@code /search}
 * @param apiKey secret; comes only from the environment (APP_WEBSEARCH_API_KEY). Blank means the assistant cannot search the web,
 *        and says so to the model, which then answers from the knowledge base or says it found nothing
 * @param sourcesFile the trusted sites searched first, relative to the datasets folder
 * @param maxResults results asked for in one search
 * @param searchesPerTurn the most searches one turn may send; a pass that finds nothing usable and the open search that follows
 *        it count as two
 * @param perStudentDaily searches a student's turns may send in a day
 * @param globalDaily searches the whole platform may send in a day; Tavily's free allowance is 1,000 credits a month
 * @param timeout how long one search may take
 * @param maxExtractChars the most of one result's text that enters the prompt
 */
@ConfigurationProperties("app.websearch")
public record WebSearchProperties(String baseUrl, String apiKey, String sourcesFile, int maxResults, int searchesPerTurn,
        int perStudentDaily, int globalDaily, Duration timeout, int maxExtractChars) {

    public WebSearchProperties {
        if (baseUrl == null || baseUrl.isBlank() || sourcesFile == null || sourcesFile.isBlank() || timeout == null) {
            throw new IllegalStateException("app.websearch: base-url, sources-file and timeout must be set.");
        }
        if (maxResults < 1 || maxResults > 20 || searchesPerTurn < 1 || perStudentDaily < 0 || globalDaily < 0
                || maxExtractChars < 200) {
            throw new IllegalStateException("app.websearch: max-results must be 1 to 20, searches-per-turn at least 1, the daily "
                    + "budgets not negative and max-extract-chars at least 200.");
        }
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
