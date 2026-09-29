package com.careerguidance.backend.knowledge;

import java.net.http.HttpClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties({KnowledgeBaseProperties.class, OllamaProperties.class})
class KnowledgeBaseConfig {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseConfig.class);

    /** Read once at startup; a missing or malformed rule file stops the backend rather than guessing values. */
    @Bean
    RetrievalRules retrievalRules(KnowledgeBaseProperties properties, JsonMapper json) {
        return RetrievalRules.load(properties.datasetsDir(), json);
    }

    @Bean
    EmbeddingClient embeddingClient(OllamaProperties ollama, RetrievalRules rules) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(ollama.connectTimeout()).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(client);
        requests.setReadTimeout(ollama.embedTimeout());
        return new OllamaEmbeddingClient(
                RestClient.builder().baseUrl(ollama.baseUrl()).requestFactory(requests).build(), rules.encoder());
    }

    @Bean
    KnowledgeBaseImporter knowledgeBaseImporter(RetrievalRules rules, KnowledgeBaseProperties properties,
            EmbeddingClient embeddings, JdbcTemplate jdbc, PlatformTransactionManager transactions, JsonMapper json) {
        return new KnowledgeBaseImporter(rules, properties.datasetsDir(), embeddings, jdbc,
                new TransactionTemplate(transactions), json);
    }

    @Bean
    RetrievalService retrievalService(RetrievalRules rules, EmbeddingClient embeddings, JdbcTemplate jdbc) {
        return new RetrievalService(rules, embeddings, jdbc);
    }

    @Bean
    DocumentRegister documentRegister(KnowledgeBaseProperties properties) {
        return DocumentRegister.load(properties.datasetsDir());
    }

    /** Built once at startup; a required credit that is missing or unfinished stops the backend here. */
    @Bean
    SourceCredits sourceCredits(KnowledgeBaseProperties properties) {
        return SourceCredits.load(properties.datasetsDir());
    }

    /** Built once at startup; an unlabelled knowledge-base category stops the backend here. */
    @Bean
    NotCoveredReply notCoveredReply(KnowledgeBaseProperties properties, JsonMapper json) {
        return NotCoveredReply.load(properties.datasetsDir(), json);
    }

    /**
     * Brings {@code kb_passages} up to the documents' version at startup. A failure (the model server not up
     * yet, say) is logged and leaves the stored passages untouched: sign-in and profiles do not depend on the
     * knowledge base, so they should not go down with it.
     */
    @Bean
    @ConditionalOnBooleanProperty("app.knowledge-base.import-on-startup")
    ApplicationRunner knowledgeBaseImportOnStartup(KnowledgeBaseImporter importer) {
        return args -> {
            try {
                importer.importIfStale();
            } catch (RuntimeException e) {
                log.error("Knowledge-base import failed; kb_passages left unchanged: {}", e.getMessage());
            }
        };
    }
}
