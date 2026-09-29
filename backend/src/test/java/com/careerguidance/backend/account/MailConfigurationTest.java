package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;

/**
 * The first real registration on the deployed server sent nothing, and logged nothing: the backend was pointed at
 * Resend's port 465, which expects TLS from the first byte, and JavaMail (plain SMTP, and no timeouts by default)
 * connected, waited for a greeting that never came, and held the connection open for ever (gotcha T32). Two
 * connections were still open hours later.
 *
 * <p>These tests hold the two settings that prevent a repeat: security and limits are in the shipped configuration,
 * and a relay that accepts the connection and never speaks makes the send fail promptly instead of hanging.
 */
@SpringBootTest(properties = {
        // Shortened only so the test need not wait 20 s; the shipped values are asserted separately below.
        "spring.mail.properties.mail.smtp.connectiontimeout=1000",
        "spring.mail.properties.mail.smtp.timeout=800",
        "spring.mail.properties.mail.smtp.writetimeout=800"})
@Import(PostgresTestcontainersConfiguration.class)
class MailConfigurationTest {

    /** A relay that accepts a connection and then says nothing at all, like a TLS port spoken to in plain text. */
    private static final ServerSocket SILENT_RELAY = silentRelay();
    private static final CountDownLatch CONNECTED = new CountDownLatch(1);

    @DynamicPropertySource
    static void relay(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.host", () -> "localhost");
        registry.add("spring.mail.port", SILENT_RELAY::getLocalPort);
    }

    @Autowired
    private JavaMailSender mailSender;

    @AfterAll
    static void close() throws Exception {
        SILENT_RELAY.close();
    }

    @Test
    void theShippedConfigurationUsesStarttlsChecksTheCertificateAndLimitsEveryWait() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties shipped = yaml.getObject();

        String prefix = "spring.mail.properties.mail.smtp.";
        assertThat(shipped.getProperty(prefix + "starttls.enable")).isEqualTo("true");
        assertThat(shipped.getProperty(prefix + "ssl.checkserveridentity")).isEqualTo("true");
        for (String limit : new String[] {"connectiontimeout", "timeout", "writetimeout"}) {
            int millis = Integer.parseInt(shipped.getProperty(prefix + limit));
            assertThat(millis).as(limit).isBetween(1_000, 60_000);
        }
    }

    @Test
    @Timeout(30) // if the regression returns, fail this test rather than hang the build
    void aRelayThatAcceptsTheConnectionAndNeverSpeaksMakesTheSendFailPromptlyInsteadOfHanging() throws Exception {
        Thread acceptor = Thread.ofVirtual().start(() -> {
            try (Socket socket = SILENT_RELAY.accept()) {
                CONNECTED.countDown();
                Thread.sleep(10_000); // holds the connection open and stays silent
            }
            catch (Exception ignored) {
                // the test ended and closed the relay
            }
        });
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom("no-reply@send.stream.sarl");
        mail.setTo("someone@strathmore.edu");
        mail.setSubject("test");
        mail.setText("test");

        long started = System.nanoTime();
        assertThatThrownBy(() -> mailSender.send(mail)).isInstanceOf(MailException.class);
        long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started);

        assertThat(CONNECTED.await(2, TimeUnit.SECONDS)).as("the mailer did try the relay").isTrue();
        assertThat(seconds).as("seconds until the send gave up").isLessThan(6);
        acceptor.interrupt();
    }

    private static ServerSocket silentRelay() {
        try {
            return new ServerSocket(0);
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
