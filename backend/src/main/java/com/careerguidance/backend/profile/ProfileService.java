package com.careerguidance.backend.profile;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FR-02. A student who has never saved a profile sees an empty one: the row is created on the first
 * save, not at registration (G-f point 5).
 */
@Service
public class ProfileService {

    private final StudentProfileRepository profiles;

    public ProfileService(StudentProfileRepository profiles) {
        this.profiles = profiles;
    }

    @Transactional(readOnly = true)
    public ProfileView view(Long userId) {
        return profiles.findByUserId(userId)
                .map(ProfileView::of)
                .orElseGet(ProfileView::empty);
    }

    /**
     * Replaces all four groups at once; the first save creates the profile. The request has already
     * passed validation, so either every group is stored or, on a validation failure, nothing is.
     * Saving never triggers a recommendation (FR-04 is "on request"; G-f point 7).
     */
    @Transactional
    public ProfileView save(Long userId, ProfileRequest request) {
        StudentProfile profile = profiles.findByUserId(userId).orElseGet(() -> new StudentProfile(userId));
        profile.replaceWith(request.declaredSkills(), request.interests(),
                request.courseHistory().toCourseHistory(), request.personalConstraints());
        return ProfileView.of(profiles.save(profile));
    }
}
