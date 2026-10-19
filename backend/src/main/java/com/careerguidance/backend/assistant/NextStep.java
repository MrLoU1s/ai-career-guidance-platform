package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One button under an answer (item A2): where it goes and what it says. The words are the server's, so the screen adds
 * none of its own; the destination is a name from a fixed list, never an address, so a message can send a student only
 * to a module of the platform. The career, when there is one, travels with the button the way the Recommendations screen
 * carries it into the CV review.
 *
 * @param kind {@code OPEN}: go to a module; {@code MORE}: "Tell me more", which asks for a fuller answer in the same
 *        conversation (item X2) and goes nowhere; {@code ASK}: one of the careers a question might mean (item U4);
 *        {@code START}: begin a conversation in a flow; {@code SAY}: send the label as the student's next message
 * @param target {@code RECOMMENDATIONS}, {@code CV_REVIEW}, {@code INTERVIEW} or {@code PROFILE}; {@code MORE} for the button of
 *        that kind
 * @param careerId the career the module opens with, or null
 */
public record NextStep(String kind, String target, String label, String careerId) {

    public static final String OPEN = "OPEN";
    public static final String MORE = "MORE";
    /** Asks the question again about one career (item U4): the button is a career's title, and the screen sends the question. */
    public static final String ASK = "ASK";
    /** Starts a conversation in a flow (items G1, G2); the target names the flow. */
    public static final String START = "START";
    /** Says something for the student: pressing it sends the label as the student's message (a choice in a flow). */
    public static final String SAY = "SAY";
    public static final String ONBOARDING = "ONBOARDING";
    public static final String EXPLORATION = "EXPLORATION";
    public static final String RECOMMENDATIONS = "RECOMMENDATIONS";
    public static final String CV_REVIEW = "CV_REVIEW";
    public static final String INTERVIEW = "INTERVIEW";
    public static final String PROFILE = "PROFILE";

    /** The "Tell me more" button (item X2); the words are the server's like every button's. */
    static NextStep more() {
        return new NextStep(MORE, MORE, "Tell me more", null);
    }

    /** A button that starts a conversation in a flow. */
    static NextStep start(String flow, String label) {
        return new NextStep(START, flow, label, null);
    }

    /** A button whose words are sent as the student's next message. */
    static NextStep say(String words) {
        return new NextStep(SAY, SAY, words, null);
    }

    /** A choice between careers: pressing it asks the student's last question again, about this career. */
    static NextStep choice(String careerId, String title) {
        return new NextStep(ASK, ASK, title, careerId);
    }

    static NextStep open(String target, String label, String careerId) {
        return new NextStep(OPEN, target, label, careerId);
    }

    /** The form stored in {@code messages.meta}. */
    Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("kind", kind);
        map.put("target", target);
        map.put("label", label);
        if (careerId != null) {
            map.put("career_id", careerId);
        }
        return map;
    }

    /** Reads the stored form; null for an entry this version does not understand. */
    public static NextStep from(Object stored) {
        if (!(stored instanceof Map<?, ?> map) || !(map.get("kind") instanceof String kind)
                || !(map.get("target") instanceof String target) || !(map.get("label") instanceof String label)) {
            return null;
        }
        return new NextStep(kind, target, label, map.get("career_id") instanceof String id ? id : null);
    }
}
