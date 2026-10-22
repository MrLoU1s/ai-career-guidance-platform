package com.careerguidance.backend.interest;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;

import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's parts (Decision 83). The instrument and the occupations' interest ratings are read once at start-up from the
 * datasets folder, so a file that is missing or malformed stops the backend here and not at a student's first press.
 */
@Configuration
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
    InterestResults interestResults(JdbcTemplate jdbc, Clock clock) {
        return new InterestResults(jdbc, clock);
    }
}
