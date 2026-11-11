package com.careerguidance.backend.profile;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import com.careerguidance.backend.picture.PictureReader;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.account.FieldRejectedException;
import com.careerguidance.backend.record.RecordEntries;

/**
 * FR-02. A student who has never saved a profile sees an empty one: the row is created on the first
 * save, not at registration (G-f point 5).
 */
@Service
public class ProfileService {

    private final StudentProfileRepository profiles;
    private final RoutePreferences routePreferences;
    private final ApplicationEventPublisher events;
    private final RecordEntries record;

    public ProfileService(StudentProfileRepository profiles, RoutePreferences routePreferences, ApplicationEventPublisher events,
            RecordEntries record) {
        this.record = record;
        this.profiles = profiles;
        this.routePreferences = routePreferences;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public ProfileView view(Long userId) {
        List<String> skills = profiles.skillsOf(userId);
        return profiles.findByUserId(userId)
                .map(profile -> ProfileView.of(profile, skills))
                .orElseGet(() -> ProfileView.of(skills));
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
        // Decision 136: the skills are the record's skill entries. A name not there yet must fit the record's rule for a new skill;
        // one carried over from before stays as it is.
        List<String> have = profiles.skillsOf(userId);
        List<String> wanted = request.declaredSkills();
        long fresh = 0;
        for (int i = 0; i < wanted.size(); i++) {
            String name = wanted.get(i);
            if (have.stream().anyMatch(name::equalsIgnoreCase)) {
                continue;
            }
            fresh++;
            if (name.length() > RecordEntries.MAX_SKILL) {
                throw new FieldRejectedException("declaredSkills[" + i + "]", "at most " + RecordEntries.MAX_SKILL + " characters");
            }
        }
        if (fresh > 0 && wanted.size() > RecordEntries.MAX_SKILLS) {
            throw new FieldRejectedException("declaredSkills", "at most " + RecordEntries.MAX_SKILLS + " entries");
        }
        record.replaceSkills(userId, wanted);
        StudentProfile profile = profiles.findByUserId(userId).orElseGet(() -> new StudentProfile(userId));
        profile.replaceWith(request.interests(), request.courseHistory().toCourseHistory(), routePreferences.normalise(ticked));
        if (request.aspiration() != null) {
            profile.setAspiration(request.aspiration());
        }
        ProfileView saved = ProfileView.of(profiles.save(profile), profiles.skillsOf(userId));
        // Decision 102(c), N-4: the programme, interests and note are read into the student's picture after this commits
        events.publishEvent(new PictureReader.Changed(userId));
        return saved;
    }
}
