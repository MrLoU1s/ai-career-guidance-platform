package com.careerguidance.backend.recommendation;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.StudentProfileRepository;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(RecommenderProperties.class)
class RecommendationConfig {

    private static final Logger log = LoggerFactory.getLogger(RecommendationConfig.class);

    /** Read once at startup; a missing or contradictory ranking configuration stops the backend here. */
    @Bean
    RecommenderRules recommenderRules(KnowledgeBaseProperties datasets, RetrievalRules retrieval, JsonMapper json) {
        return RecommenderRules.load(datasets.datasetsDir(), retrieval, json);
    }

    @Bean
    CareersImporter careersImporter(KnowledgeBaseProperties datasets, JsonMapper json, JdbcTemplate jdbc,
            PlatformTransactionManager transactions) {
        return new CareersImporter(datasets.datasetsDir(), json, jdbc, new TransactionTemplate(transactions));
    }

    @Bean
    RecommenderClient recommenderClient(RecommenderProperties properties) {
        return new HttpRecommenderClient(client(properties, properties.rankTimeout()),
                client(properties, properties.refreshTimeout()));
    }

    /**
     * HTTP/1.1 explicitly: the JDK client otherwise offers an h2c upgrade on plain HTTP, which uvicorn rejects for a
     * request with a body ("Invalid HTTP request received", then 422), found at the Stage 1 checkpoint. Ollama's
     * server accepts the upgrade, which is why the embedding client never met it.
     */
    private static RestClient client(RecommenderProperties properties, Duration readTimeout) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(properties.connectTimeout()).build());
        requests.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(requests).build();
    }

    @Bean
    CareerRanking careerRanking(RecommenderClient client, JdbcTemplate jdbc, RecommenderRules rules) {
        return new CareerRanking(client, jdbc, rules);
    }

    /** Read once at startup; a preference with no matching flag, or a template without its slots, stops the backend. */
    @Bean
    RouteNotes routeNotes(KnowledgeBaseProperties datasets, JsonMapper json) {
        return RouteNotes.load(datasets.datasetsDir(), json);
    }

    @Bean
    RecommendationService recommendationService(StudentProfileRepository profiles, CareerRanking ranking,
            RouteNotes routeNotes, JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock) {
        return new RecommendationService(profiles, ranking, routeNotes, jdbc, new TransactionTemplate(transactions),
                clock);
    }

    /**
     * Brings {@code career_records} up to the repository copy, then gives the recommender the loaded careers
     * (G-a E1). Either step may fail without stopping the backend, since sign-in, profiles and chat do not depend
     * on it: a refused import leaves the table as it was, and a recommender that is not refreshed now is refreshed
     * by the first ranking that finds it stale (R3). The import's report is logged as counts only.
     */
    @Bean
    @ConditionalOnBooleanProperty("app.careers.import-on-startup")
    ApplicationRunner careersImportOnStartup(CareersImporter importer, CareerRanking ranking) {
        return args -> {
            try {
                CareersImporter.Result result = importer.importCopy();
                result.errors().forEach(problem -> log.error("Careers import refused: {}", problem));
            } catch (RuntimeException e) {
                log.error("Careers import failed; career_records left unchanged: {}", e.getMessage());
            }
            try {
                ranking.refresh();
            } catch (RuntimeException e) {
                log.warn("Recommender not refreshed at startup; the first ranking will retry: {}", e.getMessage());
            }
        };
    }
}
