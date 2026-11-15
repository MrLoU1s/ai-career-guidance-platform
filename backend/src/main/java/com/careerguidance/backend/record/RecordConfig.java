package com.careerguidance.backend.record;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.cvcoaching.CoachingModel;
import com.careerguidance.backend.cvcoaching.CoachingProperties;
import com.careerguidance.backend.cvcoaching.CoachingVocabulary;
import com.careerguidance.backend.cvcoaching.CvText;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.memory.MemoryStore;

import tools.jackson.databind.json.JsonMapper;

/**
 * The record's wiring (FR-13). Its two model calls (a CV split, a line reworded) use coaching's model client and the one
 * {@link GenerationGuard}, so they share the platform's places and queue (NFR-11), and coaching's limits: the same CV reader, the same
 * file size, the same output cap.
 */
@Configuration
class RecordConfig {

    @Bean
    RecordEntries recordEntries(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        return new RecordEntries(jdbc, json, clock);
    }

    @Bean
    CvVersions cvVersions(JdbcTemplate jdbc, JsonMapper json, RecordEntries record, Clock clock,
            com.careerguidance.backend.targets.Targets targets, com.careerguidance.backend.recommendation.DirectionActs acts) {
        CvVersions versions = new CvVersions(jdbc, json, record, clock);
        versions.setTargets(targets);
        versions.setActs(acts);
        return versions;
    }

    @Bean
    CvBuilder cvBuilder(JdbcTemplate jdbc, RecordEntries record, EmbeddingClient encoder) {
        return new CvBuilder(jdbc, record, encoder);
    }

    @Bean
    RecordSources recordSources(JdbcTemplate jdbc, JsonMapper json, RecordEntries record, CvVersions versions, MemoryStore memory) {
        return new RecordSources(jdbc, json, record, versions, memory);
    }

    @Bean
    Stories stories(JdbcTemplate jdbc, MemoryStore memory, Clock clock) {
        return new Stories(jdbc, memory, clock);
    }

    @Bean
    CvSplitter cvSplitter(CoachingModel model, GenerationGuard guard, CoachingProperties limits) {
        return new CvSplitter(CvText.forCv(limits), model, guard, limits.maxTokens());
    }

    @Bean
    CvLineRewriter cvLineRewriter(CoachingModel model, GenerationGuard guard, CoachingVocabulary vocabulary, CoachingProperties limits) {
        return new CvLineRewriter(model, guard, vocabulary, limits.maxTokens());
    }
}
