package com.careerguidance.backend.auth;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * FR-01 sign-in. Public: this is how a token is obtained.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** FR-01 inputs. {@code keepSignedIn} is optional and false when absent (Figure 4.9). */
    public record SignInRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = PasswordRules.MAX_LENGTH) String password,
            Boolean keepSignedIn) {

        /** Surrounding spaces are removed before validation sees the address (FR-01 inputs). */
        public SignInRequest {
            email = email == null ? null : email.strip();
        }
    }

    /** FR-01 output, exactly: nothing else about the account is returned. */
    public record SignInResponse(String accessToken, String tokenType, String expiresAt, String role) {
    }

    @PostMapping("/login")
    public SignInResponse signIn(@Valid @RequestBody SignInRequest request, HttpServletRequest http) {
        AuthService.SignedIn signedIn = authService.signIn(request.email(), request.password(),
                Boolean.TRUE.equals(request.keepSignedIn()), ClientOrigin.of(http));
        return new SignInResponse(signedIn.accessToken(), "Bearer", signedIn.expiresAt().toString(),
                signedIn.role().name());
    }

    /** FR-14 rule 4: "Restore my account" on the sign-in screen; the same request and answer as sign-in. */
    @PostMapping("/restore")
    public SignInResponse restore(@Valid @RequestBody SignInRequest request, HttpServletRequest http) {
        AuthService.SignedIn signedIn = authService.restore(request.email(), request.password(),
                Boolean.TRUE.equals(request.keepSignedIn()), ClientOrigin.of(http));
        return new SignInResponse(signedIn.accessToken(), "Bearer", signedIn.expiresAt().toString(),
                signedIn.role().name());
    }
}
