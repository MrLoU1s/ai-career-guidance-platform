package com.careerguidance.backend.account;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.auth.PasswordRules;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * FR-12 registration, FR-11 recovery, and the set-password step they share. All three are public: they
 * are how a student without a working password gets one.
 */
@RestController
@RequestMapping("/api/auth")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** FR-12 inputs. No password is taken here: it is set through the emailed link. */
    public record RegistrationRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull(message = "must be accepted") @AssertTrue(message = "must be accepted") Boolean consentAccepted) {

        public RegistrationRequest {
            email = email == null ? null : email.strip();
        }
    }

    public record ResetRequest(@NotBlank @Email @Size(max = 254) String email) {

        public ResetRequest {
            email = email == null ? null : email.strip();
        }
    }

    /** FR-11 rule 8: 8 to 64 characters, no composition rules; the 72-byte limit is checked in the service. */
    public record SetPasswordRequest(
            @NotBlank @Size(max = 100) String token,
            @NotBlank @Size(min = PasswordRules.MIN_LENGTH, max = PasswordRules.MAX_LENGTH,
                    message = "8 to 64 characters") String newPassword) {
    }

    /** 202 with no body, for every well-formed request (FR-12 output). */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void register(@Valid @RequestBody RegistrationRequest request) {
        accountService.register(request.email());
    }

    /** 202 with no body, for every well-formed request (FR-11 step 1). */
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReset(@Valid @RequestBody ResetRequest request) {
        accountService.requestReset(request.email());
    }

    /** 204 on success; the student then signs in (FR-11 rule 11). */
    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPassword(@Valid @RequestBody SetPasswordRequest request) {
        accountService.setPassword(request.token(), request.newPassword());
    }
}
