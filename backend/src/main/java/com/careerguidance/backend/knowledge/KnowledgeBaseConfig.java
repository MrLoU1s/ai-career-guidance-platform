package com.careerguidance.backend.knowledge;

import java.net.http.HttpClient;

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
}
