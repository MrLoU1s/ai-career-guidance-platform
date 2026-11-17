package com.careerguidance.backend.account;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Download my data" (Decision 154): a student's own copy of everything held about them, as one JSON file. It acts only on the student the
 * token names and takes nothing from the request. Two guards, because the file holds everything: the sign-in behind the token must be
 * recent (so a session left open on a borrowed computer cannot hand it over), and a student may ask once an hour. No model is called, the
 * file is built when asked and kept nowhere, and only the fact that a copy was made is logged, never its contents.
 */
@RestController
@RequestMapping("/api/account/data-export")
@PreAuthorize("hasRole('STUDENT')")
public class AccountDataExportController {

    /** How recently the student must have signed in. */
    static final Duration RECENT_SIGN_IN = Duration.ofMinutes(15);

    /** The wait between two copies. */
    static final Duration BETWEEN_COPIES = Duration.ofHours(1);

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AccountDataExportController.class);

    private final StudentDataExport export;
    private final Clock clock;
    private final ConcurrentHashMap<Long, Instant> lastCopy = new ConcurrentHashMap<>();

    public AccountDataExportController(StudentDataExport export, Clock clock) {
        this.export = export;
        this.clock = clock;
    }

    @GetMapping
    public ResponseEntity<?> download(@AuthenticationPrincipal Jwt token) {
        long userId = Long.parseLong(token.getSubject());
        Instant now = clock.instant();
        Instant signedInAt = token.getIssuedAt();
        if (signedInAt == null || signedInAt.isBefore(now.minus(RECENT_SIGN_IN))) {
            return problem(HttpStatus.FORBIDDEN,
                    "To download your data, sign in again first. This keeps your data safe if you left a session open somewhere.");
        }
        Instant previous = lastCopy.get(userId);
        if (previous != null && previous.isAfter(now.minus(BETWEEN_COPIES))) {
            return problem(HttpStatus.TOO_MANY_REQUESTS, "You downloaded your data a moment ago. You can download it again in an hour.");
        }
        byte[] file = export.export(userId).toString().getBytes(StandardCharsets.UTF_8);
        lastCopy.put(userId, now);
        log.info("A student downloaded a copy of their data ({} bytes).", file.length);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("tunzacv-my-data-" + LocalDate.now(clock) + ".json").build().toString())
                .body(file);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, message));
    }
}
