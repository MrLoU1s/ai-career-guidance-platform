package com.careerguidance.backend.account;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.User.AddressAs;
import com.careerguidance.backend.user.UserRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/**
 * The student's name and how the app addresses them (the UI redesign, Decision 132). For the signed-in student only: the account comes from
 * the token's subject, never from the request. The name is shown inside the app and is never sent to the language model.
 */
@RestController
@RequestMapping("/api/account/me")
@PreAuthorize("hasRole('STUDENT')")
public class ProfileDisplayController {

    public record Me(String email, String name, AddressAs addressAs) {
    }

    public record MeRequest(@Size(max = 80, message = "must be 80 characters or fewer") String name, AddressAs addressAs) {
    }

    private final UserRepository users;

    public ProfileDisplayController(UserRepository users) {
        this.users = users;
    }

    @GetMapping
    public Me read(@AuthenticationPrincipal Jwt token) {
        return of(users.findById(Long.valueOf(token.getSubject())).orElseThrow());
    }

    @PutMapping
    @Transactional
    public Me change(@AuthenticationPrincipal Jwt token, @Valid @RequestBody MeRequest request) {
        User user = users.findById(Long.valueOf(token.getSubject())).orElseThrow();
        user.updateDisplay(request.name(), request.addressAs());
        return of(users.save(user));
    }

    private static Me of(User user) {
        return new Me(user.getEmail(), user.getDisplayName(), user.getAddressAs());
    }
}
