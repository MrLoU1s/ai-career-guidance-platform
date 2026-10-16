package com.careerguidance.backend.assistant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
class AssistantConfig {

    private static final Logger log = LoggerFactory.getLogger(AssistantConfig.class);

    /** Read once at start-up; a missing or malformed phrase file stops the backend rather than guessing intents. */
    @Bean
    IntentRules intentRules(KnowledgeBaseProperties knowledgeBase, AssistantProperties settings, JsonMapper json) {
        return IntentRules.load(knowledgeBase.datasetsDir().resolve(settings.intent().examplesFile()), json);
    }

    /** Read once at start-up; the careers themselves are read from the database at each turn. */
    @Bean
    EntityVocabulary entityVocabulary(KnowledgeBaseProperties knowledgeBase, AssistantProperties settings,
            JsonMapper json, JdbcTemplate jdbc) {
        return new EntityVocabulary(jdbc, EntityVocabulary.loadAliases(
                knowledgeBase.datasetsDir().resolve(settings.entities().aliasesFile()), json));
    }

    @Bean
    IntentRouter intentRouter(IntentRules rules, EmbeddingClient embeddings, AssistantProperties settings) {
        return new IntentRouter(rules, embeddings, settings.intent());
    }

    /**
     * Embeds the example phrases as the backend starts, on its own thread so startup never waits for the encoder. A
     * failure is logged and changes nothing: the first message tries again, and until it works messages are questions.
     */
    @Bean
    ApplicationRunner intentPreload(IntentRouter router, AssistantProperties settings) {
        return args -> {
            if (settings.intent().enabled() && settings.intent().preload()) {
                Thread.ofVirtual().name("intent-preload").start(() -> {
                    try {
                        router.load();
                    } catch (RuntimeException e) {
                        log.warn("Intent examples could not be embedded at start-up; the first message will try: {}",
                                e.getMessage());
                    }
                });
            }
        };
    }
}
