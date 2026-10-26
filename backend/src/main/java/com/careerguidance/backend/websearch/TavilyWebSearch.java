package com.careerguidance.backend.websearch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tavily's search API ({@code POST /search}, read on 2026-10-27 at docs.tavily.com): a basic search (one credit), cleaned extracts
 * of each page and no answer of Tavily's own, since the platform's model writes the answer and cites the pages. Nothing is logged
 * but the status of a failure: never the query.
 *
 * <p>Tavily's privacy policy (updated 24 November 2025) says query data is kept as long as it needs, may be used to improve its
 * results and may be passed to other search providers such as Google, and that personal information should not be put in a query.
 * So the assistant is told to write a general query, and {@link WebSearchService} masks it before it is sent (v2 plan 6.3).
 */
public class TavilyWebSearch implements WebSearch {

    private static final Logger log = LoggerFactory.getLogger(TavilyWebSearch.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient client;
    private final WebSearchProperties settings;

    public TavilyWebSearch(RestClient client, WebSearchProperties settings) {
        this.client = client;
        this.settings = settings;
    }

    @Override
    public List<Result> search(String query, List<String> domains, int maxResults) {
        if (!settings.configured()) {
            throw new WebSearchUnavailableException("app.websearch.api-key is not set");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        body.put("search_depth", "basic");
        body.put("topic", "general");
        body.put("max_results", maxResults);
        body.put("include_answer", false);
        body.put("include_raw_content", false);
        body.put("include_images", false);
        if (!domains.isEmpty()) {
            body.put("include_domains", domains);
        }
        String raw;
        try {
            raw = client.post().uri("/search").headers(h -> h.setBearerAuth(settings.apiKey())).body(body).retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            log.warn("The web-search service answered {}", e.getStatusCode().value());
            throw new WebSearchUnavailableException("the web-search service answered " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new WebSearchUnavailableException("the web-search service did not answer", e);
        }
        if (raw == null || raw.isBlank()) {
            throw new WebSearchUnavailableException("the web-search service returned nothing");
        }
        JsonNode root;
        try {
            root = JSON.readTree(raw);
        } catch (RuntimeException e) {
            throw new WebSearchUnavailableException("the web-search service's reply could not be read", e);
        }
        List<Result> results = new ArrayList<>();
        for (JsonNode result : root.path("results")) {
            String url = result.path("url").asString("");
            String content = result.path("content").asString("");
            if (!url.isBlank() && !content.isBlank()) {
                results.add(new Result(url.strip(), result.path("title").asString("").strip(), content.strip()));
            }
        }
        return results;
    }
}
