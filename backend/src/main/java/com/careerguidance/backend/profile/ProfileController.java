package com.careerguidance.backend.profile;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * FR-02 / UC-02, student only: view, edit and save the profile. The profile is always the caller's
 * own: the account comes from the token's subject, never from the request, so no student can name
 * another's profile (NFR-05, DR-08).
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
        return profileService.view(ownerOf(token));
    }

    /** A failed validation returns 400 naming each field, and the stored profile is unchanged (UC-02). */
    @PutMapping
    public ProfileView save(@AuthenticationPrincipal Jwt token, @Valid @RequestBody ProfileRequest request) {
        return profileService.save(ownerOf(token), request);
    }

    private static Long ownerOf(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
