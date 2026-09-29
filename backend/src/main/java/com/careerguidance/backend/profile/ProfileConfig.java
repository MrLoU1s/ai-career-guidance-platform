package com.careerguidance.backend.profile;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;

import tools.jackson.databind.json.JsonMapper;

@Configuration
class ProfileConfig {

    /** Read once at startup; a missing or malformed rule file stops the backend rather than guessing the ids. */
    @Bean
    RoutePreferences routePreferences(KnowledgeBaseProperties properties, JsonMapper json) {
        return RoutePreferences.load(properties.datasetsDir(), json);
    }
}
