package com.careerguidance.backend.websearch;

import java.util.List;

/**
 * One search of the web (v2 plan 6.6). An interface so no test calls the search service (AGENTS.md section 8);
 * {@link TavilyWebSearch} is the real one. The query it is given is already masked: nothing personal reaches it.
 */
public interface WebSearch {

    /** One page found: its address, title and the service's cleaned extract of it. */
    record Result(String url, String title, String content) {
    }

    /**
     * Throws {@link WebSearchUnavailableException} when the service cannot answer.
     *
     * @param domains the sites to search, or empty for the open web
     */
    List<Result> search(String query, List<String> domains, int maxResults);
}
