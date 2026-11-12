package com.careerguidance.backend.account;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * Sends the account messages of FR-11, FR-12 and FR-09 through the relay configured by the {@code SMTP_*} variables: Mailpit in
 * development, Resend when deployed (IR-06). Since Decision 144 each message is sent twice over, as the same words in plain text and
 * as a small HTML page in the platform's own look (the mark, the name, the code set large on a line of its own), so a mail client that
 * shows HTML shows TunzaCV and one that does not still shows every word. The mark is served from the platform's own address; where
 * images are blocked, the name stands in its place.
 *
 * <p>Sending runs on another thread and only after the transaction commits, so the request's response
 * never waits for the relay. That keeps a request for an address with an account from taking visibly
 * longer than one without (FR-11 rule 1), and a code is never mailed for a row that was rolled back.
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
        try {
            MimeMessage mail = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mail, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.mailFrom());
            helper.setTo(message.to());
            helper.setSubject(subject(message.kind()));
            helper.setText(body(message.kind(), message.code(), properties.codeLifetime()),
                    html(message.kind(), message.code(), properties.codeLifetime(), properties.baseUrl()));
            mailSender.send(mail);
        }
        catch (MailException | MessagingException ex) {
            // A mail exception's message can name the recipient, so only its type is logged (FR-11 rule 10).
            log.warn("An account message could not be sent ({}).", ex.getClass().getSimpleName());
        }
    }

    /** The subjects (Decision 112(h), reworded for codes by Decision 134). */
    static String subject(AccountMessage.Kind kind) {
        return switch (kind) {
            case FINISH_REGISTRATION -> "Your code to finish creating your account";
            case ALREADY_REGISTERED -> "You already have an account";
            case RESET -> "Your code to choose a new password";
            case ADMIN_CREATED -> "An account has been created for you";
        };
    }

    /** What the platform is, said once in the first message a student receives. */
    static final String PLATFORM = "TunzaCV, a careers assistant for Kenyan university students built as a "
            + "final-year research project at Strathmore University";

    /** The paragraphs of one message, in order; the code is one of them on its own (null for a message with none). */
    record Parts(List<String> before, String code, List<String> after) {
    }

    /**
     * The words of each message (Decision 112(h); Decision 134): what the platform is, the code on a line of its own, how long it works
     * and what to do once it has expired, and what to do if the student did not ask. No message carries a link.
     */
    static Parts parts(AccountMessage.Kind kind, String code, Duration lifetime) {
        String expiry = "The code works once and for " + lifetime.toMinutes() + " minutes. If it has expired, ask for a new one on "
                + "the same screen.";
        return switch (kind) {
            case FINISH_REGISTRATION -> new Parts(List.of(
                    "Hello,",
                    "You asked to create an account on " + PLATFORM + ".",
                    "To finish, type this code on the screen where you asked for it:"),
                    code,
                    List.of(expiry,
                    "If you did not ask for an account, you can ignore this email: no account is made without this code."));
            case ALREADY_REGISTERED -> new Parts(List.of(
                    "Hello,",
                    "Someone, probably you, tried to create an account with this address on TunzaCV. "
                            + "You already have one, so no new account was made.",
                    "If you have forgotten your password, type this code on the screen where you asked for it and choose a new one:"),
                    code,
                    List.of(expiry,
                    "If this was not you, you can ignore this email: your password has not changed."));
            case RESET -> new Parts(List.of(
                    "Hello,",
                    "Someone, probably you, asked to choose a new password for your account on TunzaCV.",
                    "Type this code on the screen where you asked for it:"),
                    code,
                    List.of(expiry,
                    "Choosing a new password signs you out on every device.",
                    "If you did not ask for this, you can ignore this email: your password has not changed."));
            case ADMIN_CREATED -> new Parts(List.of(
                    "Hello,",
                    "The administrator of " + PLATFORM + ", has created an account for this address.",
                    "To choose your password and start, open the platform, choose Forgot password? on the sign-in page and enter this "
                            + "address. A code is then sent to you here.",
                    "If you were not expecting this, you can ignore this email: no one can sign in to the account without a code "
                            + "sent to this address."),
                    null,
                    List.of());
        };
    }

    /** The plain-text body: the paragraphs with a blank line between them, the code on a line of its own. */
    static String body(AccountMessage.Kind kind, String code, Duration lifetime) {
        Parts parts = parts(kind, code, lifetime);
        StringBuilder text = new StringBuilder(String.join("\n\n", parts.before()));
        if (parts.code() != null) {
            text.append("\n\n").append(parts.code());
        }
        if (!parts.after().isEmpty()) {
            text.append("\n\n").append(String.join("\n\n", parts.after()));
        }
        return text.toString();
    }

    /** Said at the foot of every message, so a student learns to distrust a message that asks them to click. */
    static final String FOOTER = "TunzaCV never sends a link to sign in: every message carries only a code to type on the platform.";

    /**
     * The HTML body (Decision 144): one narrow column on the Warm look's paper, the mark and the name at the top, the same paragraphs,
     * the code set large in a box of its own, and the footer. Table layout and inline styles, because mail clients honour little else;
     * every colour is a literal here for the same reason. No link anywhere, so the message cannot be mistaken for one that asks for a
     * click. The words are {@link #parts}' own, escaped.
     */
    static String html(AccountMessage.Kind kind, String code, Duration lifetime, String baseUrl) {
        Parts parts = parts(kind, code, lifetime);
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">")
                .append("<title>").append(escape(subject(kind))).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#F6F1E8;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#F6F1E8;\">")
                .append("<tr><td align=\"center\" style=\"padding:32px 16px;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:520px;background:#FFFDF9;border:1px solid #E2DACB;border-radius:16px;\">")
                .append("<tr><td style=\"padding:28px 32px 8px 32px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Inter,Roboto,Arial,sans-serif;\">")
                .append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr>")
                .append("<td style=\"vertical-align:middle;padding-right:12px;\"><img src=\"").append(escape(baseUrl))
                .append("/icons/apple-touch-icon.png\" width=\"40\" height=\"40\" alt=\"\" style=\"display:block;width:40px;height:40px;border-radius:10px;\"></td>")
                .append("<td style=\"vertical-align:middle;font-size:20px;font-weight:700;color:#1F5F3F;letter-spacing:0.01em;\">TunzaCV</td>")
                .append("</tr></table></td></tr>")
                .append("<tr><td style=\"padding:8px 32px 8px 32px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Inter,Roboto,Arial,sans-serif;font-size:16px;line-height:1.6;color:#27251F;\">");
        for (String paragraph : parts.before()) {
            html.append("<p style=\"margin:0 0 14px 0;\">").append(escape(paragraph)).append("</p>");
        }
        if (parts.code() != null) {
            html.append("<p style=\"margin:8px 0 18px 0;\"><span style=\"display:inline-block;padding:14px 22px;background:#EAF0E8;border-radius:12px;")
                    .append("font-family:ui-monospace,Menlo,Consolas,monospace;font-size:32px;letter-spacing:0.18em;font-weight:700;color:#1F5F3F;\">")
                    .append(escape(parts.code())).append("</span></p>");
        }
        for (String paragraph : parts.after()) {
            html.append("<p style=\"margin:0 0 14px 0;\">").append(escape(paragraph)).append("</p>");
        }
        html.append("</td></tr>")
                .append("<tr><td style=\"padding:8px 32px 24px 32px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Inter,Roboto,Arial,sans-serif;font-size:13px;line-height:1.5;color:#6A655B;border-top:1px solid #E2DACB;\">")
                .append("<p style=\"margin:14px 0 0 0;\">").append(escape(FOOTER)).append("</p>")
                .append("</td></tr></table></td></tr></table></body></html>");
        return html.toString();
    }

    /** The five characters HTML gives a meaning, escaped; nothing else in a message is HTML. */
    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
