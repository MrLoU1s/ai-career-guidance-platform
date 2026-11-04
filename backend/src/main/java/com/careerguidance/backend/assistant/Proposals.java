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
    static final String KEEP_FACET = "KEEP_FACET";
    /** An entry for the student's record (FR-13 rule 4), saved through {@code POST /api/record/entries} on the press. */
    static final String ADD_RECORD_ENTRY = "ADD_RECORD_ENTRY";
    /** A project's status (FR-13 rule 8), set through {@code PUT /api/record/entries/{id}/status} on the press. */
    static final String SET_PROJECT_STATUS = "SET_PROJECT_STATUS";

    /** The route preferences in words, by the rule file's ids, for a card's question and the student block. */
    static final Map<String, String> ROUTE_LABELS = Map.of(
            "avoid-internship", "avoid a compulsory internship or pupillage",
            "avoid-exam", "avoid extra professional or licensure exams");

    private Proposals() {
    }

    static Card skills(List<String> skills) {
        return card(ADD_SKILLS, "skills", skills, "Add " + String.join(", ", skills) + " to the skills on your profile?");
    }

    static Card interests(List<String> interests) {
        return card(ADD_INTERESTS, "interests", interests, "Add " + String.join(", ", interests) + " to the interests on your profile?");
    }

    static Card programme(String programme) {
        return card(SET_PROGRAMME, "programme", programme, "Save \"" + programme + "\" as your programme?");
    }

    /** @param labels the preferences in words, for the question; @param ids what is stored (the rule file's ids) */
    static Card routes(List<String> ids, List<String> labels) {
        return card(SET_ROUTES, "constraints", ids, "Save these route preferences: " + String.join("; ", labels) + "?");
    }

    /**
     * A facet of the work the student would enjoy, from a guided exploration (Decision 95(f)): kept on the profile, and in memory when
     * memory is on, only on the student's press, through {@code POST /api/interests/facets}.
     */
    static Card facet(String facet) {
        return card(KEEP_FACET, "facet", facet, "Keep this on your profile, about the work you enjoy? \u201c" + facet + "\u201d");
    }

    private static Card card(String action, String key, Object value, String prompt) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", action);
        data.put(key, value);
        data.put("prompt", prompt);
        return new Card(Card.CONFIRM, data);
    }
}
