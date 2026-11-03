package com.careerguidance.backend.profile;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import com.careerguidance.backend.picture.PictureReader;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.account.FieldRejectedException;

/**
 * FR-02. A student who has never saved a profile sees an empty one: the row is created on the first
 * save, not at registration (G-f point 5).
 */
@Service
public class ProfileService {

    private final StudentProfileRepository profiles;
    private final RoutePreferences routePreferences;
    private final ApplicationEventPublisher events;

    public ProfileService(StudentProfileRepository profiles, RoutePreferences routePreferences, ApplicationEventPublisher events) {
        this.profiles = profiles;
        this.routePreferences = routePreferences;
        this.events = events;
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
        List<String> ticked = request.personalConstraints();
        for (int i = 0; i < ticked.size(); i++) {
            if (!routePreferences.isKnown(ticked.get(i))) {
                // The entry is named, never echoed: a rejected value could be anything the client typed.
                throw new FieldRejectedException("personalConstraints[" + i + "]",
                        "must be one of: " + String.join(", ", routePreferences.ids()));
            }
        }
        StudentProfile profile = profiles.findByUserId(userId).orElseGet(() -> new StudentProfile(userId));
        profile.replaceWith(request.declaredSkills(), request.interests(),
                request.courseHistory().toCourseHistory(), routePreferences.normalise(ticked));
        if (request.aspiration() != null) {
            profile.setAspiration(request.aspiration());
        }
        ProfileView saved = ProfileView.of(profiles.save(profile));
        // Decision 102(c), N-4: the programme, interests and note are read into the student's picture after this commits
        events.publishEvent(new PictureReader.Changed(userId));
        return saved;
    }
}
