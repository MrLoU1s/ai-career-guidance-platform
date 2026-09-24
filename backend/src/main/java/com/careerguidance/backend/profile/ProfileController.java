package com.careerguidance.backend.profile;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * FR-02, student only. The profile is always the caller's own: the account comes from the token's
 * subject, never from the request, so no student can name another's profile (NFR-05, DR-08).
 */
@RestController
@RequestMapping("/api/profile")
@PreAuthorize("hasRole('STUDENT')")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    public ProfileView view(@AuthenticationPrincipal Jwt token) {
        return profileService.view(Long.valueOf(token.getSubject()));
    }
}
