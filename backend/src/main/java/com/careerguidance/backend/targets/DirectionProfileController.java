package com.careerguidance.backend.targets;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Direction profiles, student only (Decision 149). {@code POST /api/directions/profiles} with {@code {title}} returns the profile for
 * that title, from the shared cache or written now by one model call charged to the caller: a current direction ("Your directions"
 * in the picker) or a title the student typed ("Something else"). 422 with the sentence the screen shows when the title is not a
 * career, is in the catalogue, carries a figure, or no profile could be written. {@code GET /api/directions/profiles/{id}} reads one.
 * A profile holds nothing personal and is the same for every student, so any student may read any profile; nothing in the reply
 * says who asked for it first.
 */
@RestController
@PreAuthorize("hasRole('STUDENT')")
public class DirectionProfileController {

    private final DirectionProfiles profiles;

    public DirectionProfileController(DirectionProfiles profiles) {
        this.profiles = profiles;
    }

    public record ProfileRequest(String title) {
    }

    @PostMapping("/api/directions/profiles")
    public Map<String, Object> profile(@AuthenticationPrincipal Jwt token, @RequestBody(required = false) ProfileRequest body) {
        return view(profiles.forTitle(Long.parseLong(token.getSubject()), body == null ? null : body.title()));
    }

    @GetMapping("/api/directions/profiles/{profileId}")
    public Map<String, Object> read(@PathVariable long profileId) {
        return view(profiles.get(profileId).orElseThrow(TargetRefused::notFound));
    }

    /** What a screen shows of a profile: the target to send back, the title, the data, the field and the notice. */
    static Map<String, Object> view(DirectionProfiles.Profile p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.id());
        m.put("target", Target.direction(p.id()).value());
        m.put("kind", Target.Kind.DIRECTION.word());
        m.put("title", p.title());
        m.put("description", p.description());
        m.put("skills", p.skills());
        m.put("knowledge", p.knowledge());
        m.put("tools", p.tools());
        m.put("activities", p.activities());
        m.put("field", p.field());
        m.put("notice", DirectionProfiles.NOTICE);
        return m;
    }
}
