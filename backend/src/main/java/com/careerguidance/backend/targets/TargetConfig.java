package com.careerguidance.backend.targets;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.cvcoaching.CoachingModel;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.recommendation.RecommenderRules;

/**
 * The wiring of direction profiles and targets (Decision 149). The one {@link GenerationGuard} is injected, so a profile's model call
 * shares the platform's places and queue (NFR-11); the model client is coaching's, an interface every test replaces.
 */
@Configuration
class TargetConfig {

    @Bean
    DirectionProfiles directionProfiles(CoachingModel model, GenerationGuard guard, EmbeddingClient embeddings,
            CareerPictures careerPictures, RecommenderRules careerRules, JdbcTemplate jdbc, Clock clock,
            com.careerguidance.backend.recommendation.DirectionActs acts) {
        DirectionProfiles profiles = new DirectionProfiles(model, guard, embeddings, careerPictures, careerRules, jdbc, clock);
        profiles.setActs(acts);
        return profiles;
    }

    @Bean
    Targets targets(JdbcTemplate jdbc, DirectionProfiles profiles, RecommenderRules careerRules, CareerPictures careerPictures) {
        return new Targets(jdbc, profiles, careerRules, careerPictures);
    }
}
