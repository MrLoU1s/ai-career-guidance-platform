package com.careerguidance.backend.websearch;

import java.net.http.HttpClient;
import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;

import tools.jackson.databind.json.JsonMapper;

/** Web search beyond the knowledge base (v2 plan 6.6; Decision 92(g)). */
@Configuration
@EnableConfigurationProperties(WebSearchProperties.class)
class WebSearchConfig {

    private static final Logger log = LoggerFactory.getLogger(WebSearchConfig.class);

    /** Read once at start-up; a missing or empty list stops the backend rather than letting the first pass search everywhere. */
    @Bean
    WebSources webSources(KnowledgeBaseProperties knowledgeBase, WebSearchProperties settings, JsonMapper json) {
        return WebSources.load(knowledgeBase.datasetsDir().resolve(settings.sourcesFile()), json);
    }

    /** A blank key is said at start-up, as for the model's key, so it is not first found by a student whose question needed the web. */
    @Bean
    WebSearch webSearch(WebSearchProperties settings) {
        if (!settings.configured()) {
            log.warn("app.websearch.api-key is not set (APP_WEBSEARCH_API_KEY): the assistant will answer without web search");
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(settings.timeout()).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(settings.timeout());
        return new TavilyWebSearch(RestClient.builder().baseUrl(settings.baseUrl()).requestFactory(requests).build(), settings);
    }

    @Bean
    WebSearchService webSearchService(WebSearch web, WebSources sources, WebSearchProperties settings, JdbcTemplate jdbc, Clock clock) {
        return new WebSearchService(web, sources, settings, jdbc, clock);
    }
}
