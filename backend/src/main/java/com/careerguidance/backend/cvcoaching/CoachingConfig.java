package com.careerguidance.backend.cvcoaching;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.llm.ChatCompletions;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.recommendation.CareerExplanations;
import com.careerguidance.backend.recommendation.RecommenderRules;
import com.careerguidance.backend.record.RecordEntries;
import com.careerguidance.backend.recommendation.DirectionActs;
import com.careerguidance.backend.targets.Targets;

import tools.jackson.databind.json.JsonMapper;

/**
 * CV coaching's wiring (Decision 98). The one {@link GenerationGuard} is injected, never a second one: coaching's model calls share
 * the platform's places and its queue with chat answers (NFR-11).
 */
@Configuration
@EnableConfigurationProperties(CoachingProperties.class)
class CoachingConfig {

    @Bean
    CoachingModel coachingModel(ChatCompletions completions, GenerationProperties generation) {
        return new CoachingModel.OpenAiCompatible(completions, generation);
    }

    @Bean
    CoachingVocabulary coachingVocabulary(KnowledgeBaseProperties datasets, JsonMapper json) {
        return CoachingVocabulary.load(datasets.datasetsDir(), json);
    }

    @Bean
    OpenDataCatalogue openDataCatalogue(KnowledgeBaseProperties datasets, JsonMapper json) {
        return OpenDataCatalogue.load(datasets.datasetsDir(), json);
    }

    @Bean
    CoachingSteps coachingSteps(CoachingModel model, GenerationGuard guard, EmbeddingClient embeddings, RetrievalService retrieval,
            CoachingVocabulary vocabulary, OpenDataCatalogue catalogue, CoachingProperties limits) {
        return new CoachingSteps(model, guard, embeddings, retrieval, vocabulary, catalogue, limits);
    }

    @Bean
    JobDescriptions jobDescriptions(JdbcTemplate jdbc, CoachingProperties limits, Clock clock) {
        return new JobDescriptions(jdbc, limits, clock);
    }

    /** A virtual thread a run: each run waits mostly on the model, and the guard bounds how many calls run at once. */
    @Bean(destroyMethod = "shutdown")
    ExecutorService coachingExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("coaching-", 0).factory());
    }

    @Bean
    CoachingRuns coachingRuns(CoachingSteps steps, JobDescriptions jobs, CareerExplanations careerGap, RecommenderRules careerRules,
            MemoryStore memory, StudentProfileRepository profiles, JdbcTemplate jdbc, JsonMapper json,
            ExecutorService coachingExecutor, CoachingProperties limits, Clock clock, RecordEntries record, Targets targets,
            DirectionActs acts) {
        CoachingRuns runs = new CoachingRuns(steps, CvText.forCv(limits), jobs, careerGap, careerRules, memory, profiles, jdbc, json,
                coachingExecutor, limits, clock, record);
        runs.setTargets(targets);
        runs.setActs(acts);
        return runs;
    }

    /** Runs a restart interrupted are closed once the platform is up, keeping the parts they stored (C6). */
    @Bean
    StaleRuns staleRuns(CoachingRuns runs) {
        return new StaleRuns(runs);
    }

    static final class StaleRuns {

        private final CoachingRuns runs;

        StaleRuns(CoachingRuns runs) {
            this.runs = runs;
        }

        @EventListener(ApplicationReadyEvent.class)
        void close() {
            runs.closeInterrupted();
        }
    }
}
