package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** The settings bind from {@code application.yml} (design record Part 9) and also stand on their defaults alone. */
class AssistantPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(AssistantProperties.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    void theDefaultsAreTheDesignRecordsForThisServer() {
        runner.run(context -> {
            AssistantProperties settings = context.getBean(AssistantProperties.class);
            assertThat(settings.studentBlock().maxTokens()).isEqualTo(80);
            assertThat(settings.memory().maxTokens()).isEqualTo(80);
            assertThat(settings.memory().extraction()).isEqualTo("off");
            assertThat(settings.summary().maxTokens()).isEqualTo(120);
            assertThat(settings.summary().verbatimExchanges()).isEqualTo(2);
            assertThat(settings.answer().shortMaxTokens()).isEqualTo(180);
            assertThat(settings.tools().nativeCalling()).isFalse();
        });
    }

    @Test
    void aSettingCanBeChangedWithoutARebuild() {
        runner.withPropertyValues("app.assistant.tools.native-calling=true", "app.assistant.answer.short-max-tokens=300")
                .run(context -> {
                    AssistantProperties settings = context.getBean(AssistantProperties.class);
                    assertThat(settings.tools().nativeCalling()).isTrue();
                    assertThat(settings.answer().shortMaxTokens()).isEqualTo(300);
                });
    }
}
