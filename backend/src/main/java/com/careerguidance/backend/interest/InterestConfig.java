package com.careerguidance.backend.interest;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;

import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's parts (Decisions 83 and 89). The instrument, the task cards and the occupations' interest ratings are read once
 * at start-up from the datasets folder, so a file that is missing or malformed stops the backend here and not at a student's first press.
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
    TaskCards taskCards(KnowledgeBaseProperties datasets, JsonMapper json) {
        return TaskCards.load(datasets.datasetsDir(), json);
    }

    @Bean
    InterestResults interestResults(JdbcTemplate jdbc, Clock clock) {
        return new InterestResults(jdbc, clock);
    }

    @Bean
    InterestCards interestCards(JdbcTemplate jdbc, TaskCards taskCards) {
        return new InterestCards(jdbc, taskCards);
    }

    @Bean
    InterestPilot interestPilot(JdbcTemplate jdbc, Clock clock, JsonMapper json, InterestProperties properties) {
        return new InterestPilot(jdbc, clock, json, properties.pilot().enabled());
    }

    @Bean
    InterestCheckService interestCheckService(InterestItems instrument, TaskCards taskCards, InterestResults results,
            InterestCards cards, InterestPilot pilot, InterestProperties properties, PlatformTransactionManager transactions) {
        return new InterestCheckService(instrument, taskCards, results, cards, pilot, properties,
                new TransactionTemplate(transactions));
    }
}
