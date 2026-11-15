package com.careerguidance.backend.recommendation;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestChecks;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.interest.UnitGroupTasks;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.llm.ChatCompletions;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.picture.StudentPicture;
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

    /** Decision 94: the fused method's rules, read once; a missing or contradictory section stops the backend here. */
    @Bean
    RankingV2Rules rankingV2Rules(KnowledgeBaseProperties datasets, JsonMapper json) {
        return RankingV2Rules.load(datasets.datasetsDir(), json);
    }

    /** Decision 94 option 1: each career's text for the fused method, from the record, KeSCO's tasks and O*NET's work settings. */
    @Bean
    CareerDocuments careerDocuments(KnowledgeBaseProperties datasets, RankingV2Rules v2, UnitGroupTasks unitGroups,
            RouteNotes routeNotes) {
        return CareerDocuments.load(datasets.datasetsDir(), v2, unitGroups, routeNotes.sentenceSplit());
    }

    @Bean
    CareerRanking careerRanking(RecommenderClient client, JdbcTemplate jdbc, RecommenderRules rules, RecommenderProperties properties,
            RankingV2Rules v2, CareerDocuments documents) {
        return new CareerRanking(client, jdbc, rules, properties.method(), v2, documents);
    }

    @Bean
    RecommendationModel recommendationModel(ChatCompletions completions, GenerationProperties generation) {
        return new RecommendationModel.OpenAiCompatible(completions, generation);
    }

    /** Decision 94 option 8: off unless app.recommender.rerank is on. */
    @Bean
    ListReorder listReorder(RecommenderProperties properties, RecommendationModel model, GenerationGuard guard, JdbcTemplate jdbc,
            Clock clock) {
        return properties.rerank() ? new ListReorder.ByModel(model, guard, jdbc, clock) : ListReorder.off();
    }

    @Bean
    CareerExplanations careerExplanations(StudentProfileRepository profiles, MemoryStore memory, InterestFacets facets,
            InterestChecks interests, UnitGroupTasks unitGroups, RecommenderRules rules, RecommendationModel model,
            GenerationGuard guard, JdbcTemplate jdbc, Clock clock, RecommenderProperties properties, StudentPicture picture,
            CareerPictures careerPictures) {
        return new CareerExplanations(profiles, memory, facets, interests, unitGroups, rules, model, guard, jdbc, clock,
                properties.method() == RecommenderProperties.Method.PICTURE_V3 ? picture : null, careerPictures);
    }

    /** Decision 142: the directions beyond the catalogue, written by the model and kept per state of the student's data. */
    @Bean
    CareerDirections careerDirections(StudentProfileRepository profiles, MemoryStore memory, InterestFacets facets, StudentPicture picture,
            CareerPictures careerPictures, RecommendationModel model, GenerationGuard guard, JdbcTemplate jdbc, Clock clock,
            RecommenderProperties properties, DirectionActs acts) {
        CareerDirections directions = new CareerDirections(profiles, memory, facets,
                properties.method() == RecommenderProperties.Method.PICTURE_V3 ? picture : null, careerPictures, model, guard, jdbc, clock);
        directions.setActs(acts);
        return directions;
    }

    /** Decision 150: what a student does with a career outside the catalogue, and the gap log's count of it. */
    @Bean
    DirectionActs directionActs(JdbcTemplate jdbc, com.careerguidance.backend.conversation.GapLog gaps) {
        return new DirectionActs(jdbc, gaps);
    }

    /** Read once at startup; a preference with no matching flag, or a template without its slots, stops the backend. */
    @Bean
    RouteNotes routeNotes(KnowledgeBaseProperties datasets, JsonMapper json) {
        return RouteNotes.load(datasets.datasetsDir(), json);
    }

    @Bean
    RecommendationService recommendationService(StudentProfileRepository profiles, CareerRanking ranking,
            RouteNotes routeNotes, JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock,
            InterestResults interestResults, InterestChecks interestChecks, OccupationInterests occupationInterests,
            InterestFacets interestFacets, MemoryStore memory, ListReorder reorder, StudentPicture picture, CareerPictures careerPictures,
            ApplicationEventPublisher events) {
        return new RecommendationService(profiles, ranking, routeNotes, jdbc, new TransactionTemplate(transactions),
                clock, interestResults, interestChecks, occupationInterests, interestFacets, memory, reorder, picture, careerPictures,
                events);
    }

    @Bean
    InterestQuestionModel interestQuestionModel(ChatCompletions completions, GenerationProperties generation) {
        return new InterestQuestionModel.OpenAiCompatible(completions, generation);
    }
}
