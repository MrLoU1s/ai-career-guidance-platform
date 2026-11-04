package com.careerguidance.backend.account;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends the three account messages of FR-11 and FR-12, in plain text, through the relay configured by
 * the {@code SMTP_*} variables: Mailpit in development, Resend when deployed (IR-06).
 *
 * <p>Sending runs on another thread and only after the transaction commits, so the request's response
 * never waits for the relay. That keeps a request for an address with an account from taking visibly
 * longer than one without (FR-11 rule 1), and a link is never mailed for a token that was rolled back.
 */
@Component
class AccountMailer {

    private static final Logger log = LoggerFactory.getLogger(AccountMailer.class);

    private final JavaMailSender mailSender;
    private final AccountProperties properties;

    AccountMailer(JavaMailSender mailSender, AccountProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void send(AccountMessage message) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(properties.mailFrom());
        mail.setTo(message.to());
        mail.setSubject(subject(message.kind()));
        mail.setText(body(message.kind(), message.link(), properties.linkLifetime()));
        try {
            mailSender.send(mail);
        }
        catch (MailException ex) {
            // A mail exception's message can name the recipient, so only its type is logged (FR-11 rule 10).
            log.warn("An account message could not be sent ({}).", ex.getClass().getSimpleName());
        }
    }

    /** The subjects (Decision 112(h); sprint-8b-specification.md, "The account emails' words"). */
    static String subject(AccountMessage.Kind kind) {
        return switch (kind) {
            case FINISH_REGISTRATION -> "Set your password to finish creating your account";
            case ALREADY_REGISTERED -> "You already have an account";
            case RESET -> "Choose a new password";
            case ADMIN_CREATED -> "An account has been created for you";
        };
    }

    /** What the platform is, said once in the first message a student receives. */
    static final String PLATFORM = "the Career Guidance Platform, a careers assistant for Kenyan university students built as a "
            + "final-year research project at Strathmore University";

    /**
     * The bodies, in plain text (Decision 112(h)): what the platform is, the link on a line of its own, how long it works and what to
     * do once it has expired, and what to do if the student did not ask.
     */
    static String body(AccountMessage.Kind kind, String link, Duration lifetime) {
        String expiry = "The link works once and for " + lifetime.toMinutes() + " minutes. If it has expired, choose "
                + "Forgot password? on the sign-in page and a new one is sent.";
        return switch (kind) {
            case FINISH_REGISTRATION -> String.join("\n\n",
                    "Hello,",
                    "You asked to create an account on " + PLATFORM + ".",
                    "To finish, choose your password here:",
                    link,
                    expiry,
                    "If you did not ask for an account, you can ignore this email: no one can use the account without this link.");
            case ALREADY_REGISTERED -> String.join("\n\n",
                    "Hello,",
                    "Someone, probably you, tried to create an account with this address on the Career Guidance Platform. "
                            + "You already have one, so no new account was made.",
                    "If you have forgotten your password, choose a new one here:",
                    link,
                    expiry,
                    "If this was not you, you can ignore this email: your password has not changed.");
            case RESET -> String.join("\n\n",
                    "Hello,",
                    "Someone, probably you, asked to reset the password of your account on the Career Guidance Platform.",
                    "To choose a new password, use this link:",
                    link,
                    expiry,
                    "Choosing a new password signs you out on every device.",
                    "If you did not ask for this, you can ignore this email: your password has not changed.");
            case ADMIN_CREATED -> String.join("\n\n",
                    "Hello,",
                    "The administrator of " + PLATFORM + ", has created an account for this address.",
                    "To choose your password and start, use this link:",
                    link,
                    expiry,
                    "If you were not expecting this, you can ignore this email: no one can sign in to the account without this "
                            + "link.");
        };
    }
}
