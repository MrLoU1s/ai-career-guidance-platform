package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-11 rule 1: the message is sent after the response, so a relay's latency cannot reveal that an
 * address has an account. The relay here takes two seconds per message, as a slow external relay might;
 * the request must still return well before that, and the message must still be sent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ PostgresTestcontainersConfiguration.class, SendAfterResponseTest.SlowRelay.class })
class SendAfterResponseTest {

    private static final Duration RELAY_DELAY = Duration.ofSeconds(2);

    @TestConfiguration(proxyBeanMethods = false)
    static class SlowRelay {

        static final CountDownLatch SENT = new CountDownLatch(1);

        @Bean
        @Primary
        JavaMailSender slowMailSender() {
            return new JavaMailSenderImpl() {
                @Override
                public void send(SimpleMailMessage... messages) {
                    slow();
                }

                /** Decision 144: the account messages are multipart, so the relay is slow on this door too. */
                @Override
                public void send(jakarta.mail.internet.MimeMessage... messages) {
                    slow();
                }

                private void slow() {
                    try {
                        Thread.sleep(RELAY_DELAY.toMillis());
                    }
                    catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    SENT.countDown();
                }
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void student() {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        User student = User.newStudent("amara@strathmore.edu", Instant.now());
        student.changePassword(passwordEncoder.encode("a password here"));
        users.save(student);
    }

    @Test
    void theResponseDoesNotWaitForTheRelay() throws Exception {
        Instant start = Instant.now();
        mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"amara@strathmore.edu\"}"))
                .andExpect(status().isAccepted());
        Duration responseTime = Duration.between(start, Instant.now());

        assertThat(responseTime).isLessThan(RELAY_DELAY.dividedBy(2));
        assertThat(SlowRelay.SENT.await(10, TimeUnit.SECONDS)).as("the message is still sent").isTrue();
    }
}
