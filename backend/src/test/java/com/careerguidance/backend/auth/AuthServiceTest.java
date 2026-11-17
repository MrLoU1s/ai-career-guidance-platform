package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-01 rule 7 in isolation: a password check runs on every path, so an unknown address costs the same
 * as a known one, and no token is issued on any failure path.
 */
class AuthServiceTest {

    private UserRepository users;
    private PasswordEncoder encoder;
    private TokenService tokens;
    private AuthService service;
    private SignInLimit limit;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        encoder = mock(PasswordEncoder.class);
        tokens = mock(TokenService.class);
        when(encoder.encode(anyString())).thenReturn("{bcrypt}decoy");
        limit = new SignInLimit(new SignInLimitProperties(8, 30, java.time.Duration.ofMinutes(15), java.time.Duration.ofSeconds(60)),
                java.time.Clock.systemUTC());
        service = new AuthService(users, encoder, tokens, limit, new PasswordChecks(3, 200), java.time.Clock.systemUTC(),
                mock(com.careerguidance.backend.account.AdminAudit.class));
    }

    @Test
    void unknownAddressStillRunsAPasswordCheck() {
        when(users.findByEmail("nobody@strathmore.edu")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.signIn("nobody@strathmore.edu", "whatever-password", false, "198.51.100.7"))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(encoder).matches("whatever-password", "{bcrypt}decoy");
        verify(tokens, never()).issue(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void accountWithoutPasswordStillRunsAPasswordCheck() {
        User unfinished = User.newStudent("unfinished@strathmore.edu", Instant.now());
        when(users.findByEmail("unfinished@strathmore.edu")).thenReturn(Optional.of(unfinished));

        assertThatThrownBy(() -> service.signIn("unfinished@strathmore.edu", "whatever-password", false, "198.51.100.7"))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(encoder).matches("whatever-password", "{bcrypt}decoy");
    }

    @Test
    void addressIsNormalisedBeforeLookup() {
        when(users.findByEmail("amara@strathmore.edu")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.signIn("  Amara@Strathmore.EDU ", "whatever-password", false, "198.51.100.7"))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(users).findByEmail("amara@strathmore.edu");
    }

    @Test
    void overlongPasswordIsRefusedWithoutReachingBcrypt() {
        User user = User.newStudent("amara@strathmore.edu", Instant.now());
        user.changePassword("{bcrypt}real");
        when(users.findByEmail("amara@strathmore.edu")).thenReturn(Optional.of(user));
        String seventyThreeBytes = "é".repeat(37); // 74 bytes in UTF-8, 37 characters

        assertThatThrownBy(() -> service.signIn("amara@strathmore.edu", seventyThreeBytes, false, "198.51.100.7"))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(encoder, never()).matches(eq(seventyThreeBytes), anyString());
    }

    @Test
    void aLimitedAttemptIsRefusedBeforeAnyLookupOrPasswordCheck() {
        for (int i = 0; i < 8; i++) {
            limit.recordFailure("amara@strathmore.edu", "203.0.113.1");
        }
        assertThatThrownBy(() -> service.signIn("amara@strathmore.edu", "whatever-password", false, "198.51.100.7"))
                .isInstanceOf(SignInLimitedException.class);
        verify(users, never()).findByEmail(anyString());
    }
}
