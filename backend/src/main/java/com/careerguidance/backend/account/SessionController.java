package com.careerguidance.backend.account;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * "Sign out of all devices" (Decision 100(b); v2 plan §6.16). Raising {@code token_version} ends every token issued
 * to the account, on every device and this one included, on its very next request ({@code AccountStateValidator}).
 * For any signed-in account; it acts only on the account the token names, and takes nothing from the request.
 */
@RestController
@RequestMapping("/api/account")
public class SessionController {

    private final UserRepository users;

    public SessionController(UserRepository users) {
        this.users = users;
    }

    @PostMapping("/sign-out-everywhere")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void signOutEverywhere(@AuthenticationPrincipal Jwt token) {
        User user = users.findById(Long.valueOf(token.getSubject())).orElseThrow();
        user.endAllSessions();
        users.save(user);
    }
}
