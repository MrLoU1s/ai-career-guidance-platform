package com.careerguidance.backend.llm;

import java.net.http.HttpClient;
import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/** The hosted model's client, its usage record and its budgets (Decision 90). */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    UsageLedger usageLedger(JdbcTemplate jdbc, Clock clock, LlmProperties settings) {
        return new UsageLedger(jdbc, clock, settings.budget());
    }

    /**
     * One {@link RestClient} for each use, because the time limit is a property of the client and a CV review may take
     * longer than a chat answer. A blank key is logged here, at start-up, so that a missing {@code APP_LLM_API_KEY} is not
     * first found by a student whose answer fails.
     */
    @Bean
    ChatCompletions chatCompletions(LlmProperties settings, UsageLedger ledger, ConsentGate consent) {
        if (settings.apiKey() == null || settings.apiKey().isBlank()) {
            log.warn("app.llm.api-key is not set (APP_LLM_API_KEY): every model call will fail until it is");
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build();
        Map<LlmUse, RestClient> clients = new EnumMap<>(LlmUse.class);
        for (LlmUse use : LlmUse.values()) {
            JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(http);
            requests.setReadTimeout(settings.timeoutFor(use));
            clients.put(use, RestClient.builder().baseUrl(settings.baseUrl()).requestFactory(requests).build());
        }
        return new ChatCompletions(clients, settings, ledger, consent);
    }
}
