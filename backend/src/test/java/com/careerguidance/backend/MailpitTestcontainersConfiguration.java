package com.careerguidance.backend;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * The deployment's own mail catcher (the same pinned image as {@code docker-compose.yml}), so tests send
 * real SMTP and read back what was actually delivered. Nothing it receives ever leaves the container.
 */
@TestConfiguration(proxyBeanMethods = false)
public class MailpitTestcontainersConfiguration {

    static final int SMTP_PORT = 1025;
    static final int API_PORT = 8025;

    @Bean
    GenericContainer<?> mailpit() {
        return new GenericContainer<>("axllent/mailpit:v1.21")
                .withExposedPorts(SMTP_PORT, API_PORT)
                .waitingFor(Wait.forHttp("/api/v1/messages").forPort(API_PORT));
    }

    @Bean
    DynamicPropertyRegistrar mailpitProperties(GenericContainer<?> mailpit) {
        return registry -> {
            registry.add("spring.mail.host", mailpit::getHost);
            registry.add("spring.mail.port", () -> mailpit.getMappedPort(SMTP_PORT));
        };
    }

    @Bean
    Mailpit mailpitClient(GenericContainer<?> mailpit) {
        return new Mailpit("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(API_PORT));
    }
}
