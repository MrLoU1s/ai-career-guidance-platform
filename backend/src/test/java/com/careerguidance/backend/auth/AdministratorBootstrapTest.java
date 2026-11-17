package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * The first administrator is made at start-up from the environment (FR-01 rule 9). Decision 154: a password that breaks the rule must never
 * stop the backend from starting, because that takes the student site down over a setting only the administrator uses (it did, on
 * 2026-11-17). The account is simply not made, and the log says why without saying the password.
 */
class AdministratorBootstrapTest {

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);

    private AdministratorBootstrap bootstrap(String email, String password) {
        when(encoder.encode(any())).thenReturn("{bcrypt}hash");
        return new AdministratorBootstrap(new AdminProperties(email, password, false), users, encoder);
    }

    @Test
    void aPasswordThatBreaksTheRuleDoesNotStopTheBackendAndMakesNoAccount() {
        when(users.existsByRole(Role.ADMINISTRATOR)).thenReturn(false);

        for (String refused : new String[] { "Password1!", "P@ssw0rd2026!", "short1!A", "nodigitsorsymbols", "has-admin-inside-Zq7!x" }) {
            assertThatCode(() -> bootstrap("admin@stream.sarl", refused).run(null)).as(refused).doesNotThrowAnyException();
        }

        verify(users, never()).save(any());
    }

    @Test
    void aGoodPasswordMakesTheAdministrator() {
        when(users.existsByRole(Role.ADMINISTRATOR)).thenReturn(false);
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        bootstrap("admin@stream.sarl", "k7#Vq2!mR9zXw4Lp").run(null);

        verify(users).save(any(User.class));
    }

    @Test
    void anExistingAdministratorIsLeftAloneWhateverTheEnvironmentSays() {
        when(users.existsByRole(Role.ADMINISTRATOR)).thenReturn(true);

        assertThatCode(() -> bootstrap("admin@stream.sarl", "weak").run(null)).doesNotThrowAnyException();

        verify(users, never()).save(any());
        assertThat(users.existsByRole(Role.ADMINISTRATOR)).isTrue();
    }

    @Test
    void nothingIsMadeWhenTheEnvironmentIsNotSet() {
        when(users.existsByRole(Role.ADMINISTRATOR)).thenReturn(false);

        assertThatCode(() -> bootstrap("", "").run(null)).doesNotThrowAnyException();

        verify(users, never()).save(any());
    }
}
