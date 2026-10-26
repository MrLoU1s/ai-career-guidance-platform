package com.careerguidance.backend.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.careerguidance.backend.websearch.WebSearch;

/**
 * The web search, stubbed (AGENTS.md section 8: no test calls Tavily). It records each query and whether it was limited to the
 * trusted sites, and returns {@link #trusted} for the first pass and {@link #open} for the open search.
 */
public class StubWebSearch implements WebSearch {

    public record Asked(String query, boolean trustedOnly) {
    }

    public final List<Asked> asked = Collections.synchronizedList(new ArrayList<>());
    public volatile List<Result> trusted = List.of();
    public volatile List<Result> open = List.of();

    public void reset() {
        asked.clear();
        trusted = List.of();
        open = List.of();
    }

    @Override
    public List<Result> search(String query, List<String> domains, int maxResults) {
        asked.add(new Asked(query, !domains.isEmpty()));
        return domains.isEmpty() ? open : trusted;
    }
}
