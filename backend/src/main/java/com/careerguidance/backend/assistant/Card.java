package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A card under an answer (item A3): data the screen draws in its own tokens, never prose the model wrote. The platform
 * builds every card from its own records and stores it with the assistant's message, so a reopened conversation shows what
 * was shown. A card carries identifiers, titles and fields of the careers dataset and, for a proposal, the change offered;
 * it never carries a score, percentage, fit label or match explanation (FR-04's non-outputs hold in chat).
 *
 * @param type one of the names below; a screen that does not know a type shows nothing for it
 * @param data the card's fields
 */
public record Card(String type, Map<String, Object> data) {

    /** The careers of FR-04 for the caller, in rank order (item A1a). */
    public static final String RECOMMENDATIONS = "RECOMMENDATIONS";
    /** One career's recorded facts (item A1b). */
    public static final String CAREER_FACTS = "CAREER_FACTS";
    /** Two careers side by side (item A1c). */
    public static final String COMPARISON = "COMPARISON";
    /** The caller's last CV review: which of the career's skills it showed and which it did not (item A1d). */
    public static final String LAST_CV_REVIEW = "LAST_CV_REVIEW";
    /** A change to the profile the assistant offers; nothing is saved until the student presses the button (item A1e). */
    public static final String CONFIRM = "CONFIRM";
    /** A draft the student edits and copies (Decision 143(d)): a cover letter, an application email or a follow-up email. */
    public static final String DRAFT = "DRAFT";

    /** The form stored in {@code messages.meta}: the type, then the card's fields. */
    Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", type);
        map.putAll(data);
        return map;
    }
}
