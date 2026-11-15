package com.careerguidance.backend.interview;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.assistant.InputScreen;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.cvcoaching.CoachingModel;
import com.careerguidance.backend.cvcoaching.CoachingSteps;
import com.careerguidance.backend.cvcoaching.CoachingVocabulary;
import com.careerguidance.backend.cvcoaching.JobDescriptions;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.recommendation.RecommenderRules;
import com.careerguidance.backend.websearch.WebSearchService;
import com.careerguidance.backend.record.RecordEntries;

import tools.jackson.databind.json.JsonMapper;

/**
 * Interview practice's wiring (Decision 99). The one {@link GenerationGuard} is injected, never a second one: its model calls share
 * the platform's places and queue (NFR-11), and the model client is coaching's, through the same door ({@code LlmCall}, use
 * INTERVIEW).
 */
@Configuration
@EnableConfigurationProperties(InterviewProperties.class)
class InterviewConfig {

    @Bean
    InterviewFormats interviewFormats(KnowledgeBaseProperties datasets, JsonMapper json) {
        return InterviewFormats.load(datasets.datasetsDir(), json);
    }

    @Bean
    InterviewPlanner interviewPlanner(CoachingModel model, GenerationGuard guard, CoachingSteps coaching, EmbeddingClient embeddings,
            RetrievalService retrieval, WebSearchService web, MemoryStore memory, CoachingVocabulary vocabulary,
            InterviewProperties limits) {
        return new InterviewPlanner(model, guard, coaching, embeddings, retrieval, web, memory, vocabulary, limits);
    }

    @Bean
    InterviewCoach interviewCoach(CoachingModel model, GenerationGuard guard, CoachingVocabulary vocabulary, InterviewProperties limits) {
        return new InterviewCoach(model, guard, vocabulary, limits);
    }

    /** A virtual thread a preparation: each waits mostly on the model, and the guard bounds how many calls run at once. */
    @Bean(destroyMethod = "shutdown")
    ExecutorService interviewExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("interview-", 0).factory());
    }

    @Bean
    InterviewSessions interviewSessions(InterviewPlanner planner, InterviewCoach coach, InterviewFormats formats, JobDescriptions jobs,
            InputScreen screen, MemoryStore memory, GenerationGuard guard, RecommenderRules careerRules, JdbcTemplate jdbc,
            JsonMapper json, ExecutorService interviewExecutor, InterviewProperties limits, Clock clock, RecordEntries record,
            com.careerguidance.backend.knowledge.EmbeddingClient encoder, com.careerguidance.backend.targets.Targets targets,
            com.careerguidance.backend.recommendation.DirectionActs acts) {
        InterviewSessions sessions = new InterviewSessions(planner, coach, formats, jobs, screen, memory, guard, careerRules, jdbc,
                json, interviewExecutor, limits, clock, encoder);
        sessions.setRecord(record);
        sessions.setTargets(targets);
        sessions.setActs(acts);
        return sessions;
    }

    /** Sessions a restart interrupted are failed once the platform is up. */
    @Bean
    InterruptedSessions interruptedInterviewSessions(InterviewSessions sessions) {
        return new InterruptedSessions(sessions);
    }

    static final class InterruptedSessions {

        private final InterviewSessions sessions;

        InterruptedSessions(InterviewSessions sessions) {
            this.sessions = sessions;
        }

        @EventListener(ApplicationReadyEvent.class)
        void close() {
            sessions.closeInterrupted();
        }
    }
}
