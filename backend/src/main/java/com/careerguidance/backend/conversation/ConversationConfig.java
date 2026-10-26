package com.careerguidance.backend.conversation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.llm.ChatCompletions;

@Configuration
@EnableConfigurationProperties(GenerationProperties.class)
class ConversationConfig {

    @Bean
    GenerationClient generationClient(ChatCompletions completions, GenerationProperties settings) {
        return new OpenAiCompatibleGenerationClient(completions, settings);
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
}
