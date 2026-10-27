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
    void theDefaultsAreVersionTwosForThisServer() {
        runner.run(context -> {
            AssistantProperties settings = context.getBean(AssistantProperties.class);
            assertThat(settings.studentBlock().maxTokens()).isEqualTo(400);
            assertThat(settings.memory().maxTokens()).isEqualTo(800);
            assertThat(settings.memory().extraction()).isEqualTo("quiet");
            assertThat(settings.memory().quietAfter()).isEqualTo(java.time.Duration.ofMinutes(30));
            assertThat(settings.summary().maxTokens()).isEqualTo(300);
            assertThat(settings.summary().on()).isTrue();
            assertThat(settings.answer().maxTokens()).isEqualTo(1200);
            assertThat(settings.tools().maxRounds()).isEqualTo(4);
            assertThat(settings.prompt().historyTokens()).isEqualTo(24000);
            assertThat(settings.screen().rulesFile()).isEqualTo("assistant/screen-rules.json");
        });
    }

    @Test
    void aSettingCanBeChangedWithoutARebuild() {
        runner.withPropertyValues("app.assistant.tools.max-rounds=2", "app.assistant.answer.max-tokens=300")
                .run(context -> {
                    AssistantProperties settings = context.getBean(AssistantProperties.class);
                    assertThat(settings.tools().maxRounds()).isEqualTo(2);
                    assertThat(settings.answer().maxTokens()).isEqualTo(300);
                });
    }

    @Test
    void aLoopWithNoRoundIsRefusedAtStartUp() {
        runner.withPropertyValues("app.assistant.tools.max-rounds=0").run(context -> assertThat(context).hasFailed());
    }
}
