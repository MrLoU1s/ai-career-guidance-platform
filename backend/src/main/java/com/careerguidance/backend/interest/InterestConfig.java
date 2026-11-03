package com.careerguidance.backend.interest;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.InputScreen;
import com.careerguidance.backend.conversation.BackgroundWork;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.recommendation.InterestQuestionModel;

import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's parts (Decisions 83, 89 and 95). The instrument, the unit groups' task lists and the occupations' interest
 * ratings are read once at start-up from the datasets folder, so a file that is missing or malformed stops the backend here and not
 * at a student's first press.
 */
@Configuration
@EnableConfigurationProperties(InterestProperties.class)
class InterestConfig {

    @Bean
    InterestItems interestItems(KnowledgeBaseProperties datasets, JsonMapper json) {
        return InterestItems.load(datasets.datasetsDir(), json);
    }

    @Bean
    InterestAttribution interestAttribution(KnowledgeBaseProperties datasets, InterestItems instrument) {
        return InterestAttribution.load(datasets.datasetsDir(), instrument.sourceId());
    }

    @Bean
    OccupationInterests occupationInterests(KnowledgeBaseProperties datasets) {
        return OccupationInterests.load(datasets.datasetsDir());
    }

    @Bean
    UnitGroupTasks unitGroupTasks(KnowledgeBaseProperties datasets, JsonMapper json) {
        return UnitGroupTasks.load(datasets.datasetsDir(), json);
    }

    @Bean
    InterestResults interestResults(JdbcTemplate jdbc, Clock clock) {
        return new InterestResults(jdbc, clock);
    }

    @Bean
    InterestFacets interestFacets(JdbcTemplate jdbc, Clock clock) {
        return new InterestFacets(jdbc, clock);
    }

    /** Decision 102(a): the job that labels facets with no direction and strength yet. */
    @Bean
    FacetLabels facetLabels(InterestFacets facets, InterestQuestionModel model, GenerationGuard guard, BackgroundWork background,
            InputScreen screen, ApplicationEventPublisher events) {
        return new FacetLabels(facets, model, guard, background, screen, events);
    }

    @Bean
    InterestPilot interestPilot(JdbcTemplate jdbc, Clock clock, InterestProperties properties) {
        return new InterestPilot(jdbc, clock, properties.pilot().enabled());
    }

    @Bean
    InterestCheckService interestCheckService(InterestItems instrument, InterestResults results, InterestFacets facets,
            MemoryStore memory, InterestPilot pilot, InterestProperties properties, PlatformTransactionManager transactions) {
        return new InterestCheckService(instrument, results, facets, memory, pilot, properties, new TransactionTemplate(transactions));
    }
}
