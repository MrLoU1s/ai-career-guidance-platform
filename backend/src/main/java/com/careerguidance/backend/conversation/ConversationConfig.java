package com.careerguidance.backend.conversation;

import java.net.http.HttpClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.OllamaProperties;

@Configuration
@EnableConfigurationProperties(GenerationProperties.class)
class ConversationConfig {

    private static final Logger log = LoggerFactory.getLogger(ConversationConfig.class);

    @Bean
    GenerationClient generationClient(OllamaProperties ollama, GenerationProperties settings) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(client);
        requests.setReadTimeout(settings.timeout());
        return new OllamaGenerationClient(
                RestClient.builder().baseUrl(ollama.baseUrl()).requestFactory(requests).build(), settings);
    }

    @Bean
    PromptBuilder promptBuilder(NotCoveredReply notCovered, GenerationProperties settings,
            com.careerguidance.backend.assistant.AssistantProperties assistant, DocumentRegister register) {
        var prompt = assistant.prompt();
        // with carrying off, the rolling summary (item M1) keeps fewer turns word for word and summarises the rest
        int verbatim = assistant.summary().on() ? assistant.summary().verbatimExchanges() : settings.historyExchanges();
        return new PromptBuilder(notCovered.coveredTopics(), verbatim,
                new PromptBuilder.Carry(prompt.carryPassages(), prompt.carriedExchanges(), prompt.carryStep()),
                register::originLabel);
    }

    @Bean
    GenerationGuard generationGuard(GenerationProperties settings) {
        return new GenerationGuard(settings.maxConcurrent(), settings.queueDepth());
    }

    /** Idle-time jobs (design record 3.8; Decision 80(f)): the rolling summary and, where switched on, extracted notes. */
    @Bean
    BackgroundWork backgroundWork(GenerationGuard guard, com.careerguidance.backend.assistant.AssistantProperties assistant) {
        return new IdleBackgroundWork(guard, assistant.background().enabled(), assistant.background().pause());
    }

    /**
     * Loads the language model as the backend starts, on its own thread so startup never waits for it (about 100 s from
     * disk on the deployed instance). With keep-alive negative, the model then stays loaded. A failure is logged and
     * changes nothing: the first question simply loads the model itself.
     */
    @Bean
    @ConditionalOnBooleanProperty("app.generation.warm-up-on-startup")
    ApplicationRunner generationWarmUp(GenerationClient generation) {
        return args -> Thread.ofVirtual().name("generation-warm-up").start(() -> {
            long started = System.nanoTime();
            try {
                generation.warmUp();
                log.info("Language model loaded in {} s", (System.nanoTime() - started) / 1_000_000_000);
            } catch (RuntimeException e) {
                log.warn("Language model warm-up failed; the first question will load it: {}", e.getMessage());
            }
        });
    }
}
