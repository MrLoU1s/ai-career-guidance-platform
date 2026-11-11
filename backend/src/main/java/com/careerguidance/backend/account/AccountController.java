package com.careerguidance.backend.account;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.auth.ClientOrigin;
import com.careerguidance.backend.auth.PasswordRules;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * FR-12 creating an account, FR-11 recovery, the code that proves the address for both, and the set-password step they share
 * (Decision 134; sprint-8e-specification.md). All are public: they are how someone without a working password gets one.
 */
@RestController
@RequestMapping("/api/auth")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** FR-12 inputs: a name, an address at any domain, and the consent. No password is taken here: it is chosen after the code. */
    public record RegistrationRequest(
            @NotBlank(message = "Enter your name") @Size(max = 80, message = "at most {max} characters") String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull(message = "must be accepted") @AssertTrue(message = "must be accepted") Boolean consentAccepted) {

        public RegistrationRequest {
            email = email == null ? null : email.strip();
            name = name == null ? null : name.strip().replaceAll("\\s+", " ");
        }
    }

    public record ResetRequest(@NotBlank @Email @Size(max = 254) String email) {

        public ResetRequest {
            email = email == null ? null : email.strip();
        }
    }

    /**
     * The code typed back.
     *
     * @param purpose {@code register} or {@code reset}
     * @param name the name typed at sign-up, sent again here because the account is created only now
     * @param consentAccepted the consent ticked at sign-up, sent again for the same reason
     */
    public record VerifyRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @jakarta.validation.constraints.Pattern(regexp = "register|reset", message = "must be register or reset") String purpose,
            @NotBlank @Size(max = 12) String code,
            @Size(max = 80, message = "at most {max} characters") String name,
            Boolean consentAccepted) {

        public VerifyRequest {
            email = email == null ? null : email.strip();
            name = name == null ? null : name.strip().replaceAll("\\s+", " ");
        }
    }

    /** The token for the set-password step: short-lived, single use, never emailed. */
    public record VerifiedResponse(String token) {
    }

    /**
     * The password rule (Decision 100(a)) is checked in the service, as one sentence naming everything still
     * needed; the size here only bounds the request.
     */
    public record SetPasswordRequest(
            @NotBlank @Size(max = 100) String token,
            @NotBlank @Size(max = 4 * PasswordRules.MAX_LENGTH) String newPassword) {
    }

    /** 202 with no body, for every well-formed request (FR-12 rule 1): it never says whether the address has an account. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void register(@Valid @RequestBody RegistrationRequest request, HttpServletRequest http) {
        accountService.register(request.email(), ClientOrigin.of(http));
    }

    /** 202 with no body, for every well-formed request (FR-11 step 1). */
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReset(@Valid @RequestBody ResetRequest request, HttpServletRequest http) {
        accountService.requestReset(request.email(), ClientOrigin.of(http));
    }

    /** 200 with the set-password token for a proved code; one 400 for every code that does not prove its address. */
    @PostMapping("/code/verify")
    public VerifiedResponse verify(@Valid @RequestBody VerifyRequest request, HttpServletRequest http) {
        AccountCodes.Purpose purpose = "reset".equals(request.purpose()) ? AccountCodes.Purpose.RESET : AccountCodes.Purpose.REGISTER;
        return new VerifiedResponse(accountService.verifyCode(request.email(), purpose, request.code(), request.name(),
                Boolean.TRUE.equals(request.consentAccepted()), ClientOrigin.of(http)));
    }

    /** 204 on success; the student then signs in (FR-11 rule 11). */
    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPassword(@Valid @RequestBody SetPasswordRequest request) {
        accountService.setPassword(request.token(), request.newPassword());
    }
}
