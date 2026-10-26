package com.careerguidance.backend.assistant;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
class AssistantConfig {

    /** Read once at start-up; a missing or malformed rule file stops the backend rather than letting distress through unseen. */
    @Bean
    InputScreen inputScreen(KnowledgeBaseProperties knowledgeBase, AssistantProperties settings, JsonMapper json) {
        return InputScreen.load(knowledgeBase.datasetsDir().resolve(settings.screen().rulesFile()), json);
    }

    /** Read once at start-up; the careers themselves are read from the database at each turn. */
    @Bean
    EntityVocabulary entityVocabulary(KnowledgeBaseProperties knowledgeBase, AssistantProperties settings,
            JsonMapper json, JdbcTemplate jdbc) {
        return new EntityVocabulary(jdbc, EntityVocabulary.loadAliases(
                knowledgeBase.datasetsDir().resolve(settings.entities().aliasesFile()), json));
    }
}
