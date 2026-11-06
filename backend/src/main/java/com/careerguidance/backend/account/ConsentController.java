package com.careerguidance.backend.account;

import java.time.Clock;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * Consent to the current statement (v2 plan 6.3, item 1.8), for the signed-in student only. An account created before version 2
 * agreed to version 1's statement, so it is asked again here at its next sign-in, and the model is refused it until it agrees
 * ({@link JdbcConsentGate}). The account comes from the token's subject, never from the request.
 */
@RestController
@RequestMapping("/api/account/consent")
@PreAuthorize("hasRole('STUDENT')")
public class ConsentController {

    /**
     * @param version the current statement's version; @param agreed whether this student has agreed to it; @param agreedVersion the
     *     version this student last agreed to (1 for an account made before version 2), so that the screen can say what changed since
     */
    public record ConsentStatus(int version, boolean agreed, int agreedVersion) {
    }

    public record ConsentRequest(
            @NotNull(message = "must be accepted") @AssertTrue(message = "must be accepted") Boolean accepted) {
    }

    private final UserRepository users;
    private final Clock clock;

    public ConsentController(UserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    @GetMapping
    public ConsentStatus status(@AuthenticationPrincipal Jwt token) {
        User user = users.findById(Long.valueOf(token.getSubject())).orElseThrow();
        return new ConsentStatus(User.CONSENT_VERSION, user.getConsentVersion() >= User.CONSENT_VERSION, user.getConsentVersion());
    }

    /** The student agreed to the current statement; the time and the version are recorded, and nothing else changes. */
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void accept(@AuthenticationPrincipal Jwt token, @Valid @RequestBody ConsentRequest request) {
        User user = users.findById(Long.valueOf(token.getSubject())).orElseThrow();
        user.acceptCurrentConsent(clock.instant());
        users.save(user);
    }
}
