package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The cards that offer a change to the profile (items A1e, G1, G2). Each is a proposal: nothing is saved until the student
 * presses Add, and then the screen sends the change through {@code PUT /api/profile}, so FR-02's caps and messages apply
 * (design record 3.9). The card holds the change and the question put to the student, and nothing else.
 */
final class Proposals {

    static final String ADD_SKILLS = "ADD_SKILLS";
    static final String SET_PROGRAMME = "SET_PROGRAMME";
    static final String ADD_INTERESTS = "ADD_INTERESTS";
    static final String SET_ROUTES = "SET_ROUTES";
    static final String SET_ASPIRATION = "SET_ASPIRATION";

    /**
     * Decision 73: said wherever the note is offered or edited. Interface copy by Sonnet for Muiyuro's approval, not a model prompt.
     * It states what the note is used for, who sees it, how to change it, and what removes it.
     */
    static final String ASPIRATION_CONSENT = "It stays on your profile, only you can see it, you can edit or delete it on the Profile "
            + "screen, and it is erased if you delete your account.";

    private Proposals() {
    }

    static Card skills(List<String> skills) {
        return card(ADD_SKILLS, "skills", skills, "Add " + String.join(", ", skills) + " to the skills on your profile?");
    }

    static Card interests(List<String> interests) {
        return card(ADD_INTERESTS, "interests", interests, "Add " + String.join(", ", interests) + " to the interests on your profile?");
    }

    /** The student's own words about what they enjoy, offered for keeping so the Recommendations screen can show careers close to them. */
    static Card aspiration(String note) {
        return card(SET_ASPIRATION, "aspiration", note, "Keep this note about what you enjoy on your profile, so the Recommendations "
                + "screen can also show careers close to it? \"" + note + "\" " + ASPIRATION_CONSENT);
    }

    static Card programme(String programme) {
        return card(SET_PROGRAMME, "programme", programme, "Save \"" + programme + "\" as your programme?");
    }

    /** @param labels the preferences in words, for the question; @param ids what is stored (the rule file's ids) */
    static Card routes(List<String> ids, List<String> labels) {
        return card(SET_ROUTES, "constraints", ids, "Save these route preferences: " + String.join("; ", labels) + "?");
    }

    private static Card card(String action, String key, Object value, String prompt) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", action);
        data.put(key, value);
        data.put("prompt", prompt);
        return new Card(Card.CONFIRM, data);
    }
}
