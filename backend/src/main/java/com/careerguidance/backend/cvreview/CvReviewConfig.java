package com.careerguidance.backend.cvreview;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.llm.ChatCompletions;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.recommendation.RecommenderRules;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(CvReviewProperties.class)
class CvReviewConfig {

    /** The review's own model call: a JSON schema, its own output cap, and the COACHING use's model and time limit. */
    @Bean
    CvReviewModel cvReviewModel(ChatCompletions completions, GenerationProperties generation, CvReviewProperties review) {
        return new OpenAiCompatibleCvReviewModel(completions, generation, review);
    }

    /**
     * The one {@link GenerationGuard} bean is injected, never a second one: a review and a chat answer share the platform's
     * model-call places and its queue (NFR-11; Decision 58, R2(e)).
     */
    @Bean
    CvReviewService cvReviewService(CvReviewProperties review, JsonMapper json, CvReviewModel model,
            GenerationGuard guard, EmbeddingClient embeddings, RetrievalService retrieval, DocumentRegister register,
            RecommenderRules careerRules, CvReviewRepository reviews, JdbcTemplate jdbc,
            PlatformTransactionManager transactions, Clock clock, com.careerguidance.backend.memory.MemoryStore memory) {
        return new CvReviewService(new CvText(review), new CvReviewPrompt(review.maxSuggestionsPerPanel()),
                new CvReviewChecks(json, review.maxSuggestionsPerPanel()), model, guard, embeddings, retrieval,
                register, careerRules, reviews, jdbc, new TransactionTemplate(transactions), clock, review.guidanceDocuments(),
                memory);
    }
}
