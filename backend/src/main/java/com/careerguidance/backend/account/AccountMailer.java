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

    static String subject(AccountMessage.Kind kind) {
        return switch (kind) {
            case FINISH_REGISTRATION -> "Finish creating your account — Career Guidance Platform";
            case ALREADY_REGISTERED -> "You already have an account — Career Guidance Platform";
            case RESET -> "Reset your password — Career Guidance Platform";
            case ADMIN_CREATED -> "Your account has been created — Career Guidance Platform";
        };
    }

    static String body(AccountMessage.Kind kind, String link, Duration lifetime) {
        String expiry = "This link works once and expires in " + lifetime.toMinutes() + " minutes.";
        return switch (kind) {
            case FINISH_REGISTRATION -> String.join("\n\n",
                    "To finish creating your account, set your password here:",
                    link,
                    expiry,
                    "If you did not ask to create an account, you can ignore this email; "
                            + "no one can sign in to it without this link.");
            case ALREADY_REGISTERED -> String.join("\n\n",
                    "Someone, probably you, tried to create an account with this address. You already have one.",
                    "To set a new password, use this link:",
                    link,
                    expiry,
                    "If this wasn't you, you can ignore this email; your password has not changed.");
            case RESET -> String.join("\n\n",
                    "To reset your password, use this link:",
                    link,
                    expiry,
                    "If you did not ask to reset your password, you can ignore this email; "
                            + "your password has not changed.");
            case ADMIN_CREATED -> String.join("\n\n",
                    "An administrator has created an account for this address on the Career Guidance Platform.",
                    "To choose your password, use this link:",
                    link,
                    expiry,
                    "If you were not expecting this, you can ignore this email; "
                            + "no one can sign in to the account without this link.");
        };
    }
}
