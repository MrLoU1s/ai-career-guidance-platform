package com.careerguidance.backend.conversation;

import java.net.http.HttpClient;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.OllamaProperties;

@Configuration
@EnableConfigurationProperties(GenerationProperties.class)
class ConversationConfig {

    @Bean
    GenerationClient generationClient(OllamaProperties ollama, GenerationProperties settings) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(client);
        requests.setReadTimeout(settings.timeout());
        return new OllamaGenerationClient(
                RestClient.builder().baseUrl(ollama.baseUrl()).requestFactory(requests).build(), settings);
    }

    @Bean
    PromptBuilder promptBuilder(NotCoveredReply notCovered, GenerationProperties settings) {
        return new PromptBuilder(notCovered.coveredTopics(), settings.historyExchanges());
    }

    @Bean
    GenerationGuard generationGuard(GenerationProperties settings) {
        return new GenerationGuard(settings.maxConcurrent(), settings.queueDepth());
    }
}
