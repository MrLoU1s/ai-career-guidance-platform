package com.careerguidance.backend.conversation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.llm.ChatCompletions;

/** Scheduling is on for the memory job that reads quiet conversations (v2 plan 6.9). */
@Configuration
@EnableScheduling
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

    /** Background jobs (design record 3.8; plan M-21): extracted notes, where switched on. Ordinary jobs, one at a time. */
    @Bean
    BackgroundWork backgroundWork(com.careerguidance.backend.assistant.AssistantProperties assistant) {
        return new QueuedBackgroundWork(assistant.background().enabled());
    }

    /** One round of the guidance turn's tool loop (Decision 92(a)), through the one door to the hosted model. */
    @Bean
    ChatModel chatModel(ChatCompletions completions, GenerationProperties settings) {
        return new OpenAiCompatibleChatModel(completions, settings);
    }
}
