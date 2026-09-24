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
}
