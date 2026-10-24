package com.careerguidance.backend.recommendation;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.interest.InterestCards;
import com.careerguidance.backend.interest.InterestItems;
import com.careerguidance.backend.interest.InterestProperties;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.interest.TaskCards;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.StudentProfileRepository;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(RecommenderProperties.class)
class RecommendationConfig {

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
            RouteNotes routeNotes, JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock,
            InterestResults interestResults, OccupationInterests occupationInterests, InterestCards interestCards,
            TaskCards taskCards) {
        return new RecommendationService(profiles, ranking, routeNotes, jdbc, new TransactionTemplate(transactions),
                clock, interestResults, occupationInterests, interestCards, taskCards);
    }

    /** The second part of the interest check (Decision 89(b)): which card comes next. Stateless, stores and logs nothing. */
    @Bean
    InterestCardService interestCardService(InterestItems instrument, OccupationInterests occupationInterests,
            TaskCards taskCards, CareerRanking ranking, JdbcTemplate jdbc, InterestProperties properties) {
        return new InterestCardService(instrument, occupationInterests, taskCards, ranking, jdbc, properties);
    }
}
