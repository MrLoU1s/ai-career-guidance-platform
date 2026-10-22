package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.List;

/**
 * The answer to a vague "okay, now what?" (where-to-start plan, Phase 1): built by rule, with no retrieval and no model call, from
 * three things only: the dashboard's suggestion for the student (item J2's rules, {@link NextStepSuggestion}), the flow the
 * conversation has just finished, and the career it is about. It also answers a message that would start again the flow the
 * conversation has just finished, so a finished exploration is offered again by a button, never restarted by a vague message.
 *
 * <p>Muiyuro's transcript of 2026-10-21 is why: "okay now what?" got the not-covered reply, and "what should i do now?" the four
 * questions again. A document cannot know where a student is, so this is not left to the platform guide (Decision 81(d)).
 */
public final class WhatNext {

    public static final String AFTER_EXPLORATION = "You've finished the exploration.";
    static final String AFTER_ONBOARDING = "Your profile questions are done.";
    static final String ADD_FIRST = "If you haven't yet, press Add on the suggestions you want to keep.";

    static final String SET_UP = "A good next step is to set up your profile. Your programme and one skill are enough for me to "
            + "suggest careers that fit it.";
    static final String SEE_CAREERS = "A good next step is to see the careers ranked from your profile.";
    static final String SEE_AGAIN = "Then see your careers again, ranked from your profile as it is now.";
    static final String REVIEW_CV = "A good next step is to review your CV for %s, the first career on your list.";
    static final String PRACTISE = "A good next step is to practise an interview for %s, the first career on your list.";
    static final String ALL_DONE = "You have set up your profile, seen your careers, reviewed a CV and practised an interview. From "
            + "here you could ask me about any career on your list, compare two of them, or practise again.";
    static final String ALSO = "You can also review your CV or practise an interview for %s.";
    static final String CLOSING = "Or ask me anything about a career, a CV or an interview.";
    static final String EXPLORE_AGAIN = "Start the exploration again";

    /** The text and the buttons, before they become a reply. */
    record Composed(String text, List<NextStep> buttons) {
    }

    private WhatNext() {
    }

    /**
     * @param suggestion the dashboard's suggestion for this student, or null when every step of item J2 is done
     * @param endedFlow the flow the conversation has just finished, or null
     * @param focusCareerId the career the conversation is about, or null
     * @param focusTitle its title, or null
     */
    static Composed compose(NextStep suggestion, String endedFlow, String focusCareerId, String focusTitle) {
        List<String> sentences = new ArrayList<>();
        List<NextStep> buttons = new ArrayList<>();
        boolean profileFlow = ExplorationFlow.NAME.equals(endedFlow) || OnboardingFlow.NAME.equals(endedFlow);
        if (ExplorationFlow.NAME.equals(endedFlow)) {
            sentences.add(AFTER_EXPLORATION);
        } else if (OnboardingFlow.NAME.equals(endedFlow)) {
            sentences.add(AFTER_ONBOARDING);
        }
        if (profileFlow) {
            sentences.add(ADD_FIRST);
        }
        String target = suggestion == null ? null : suggestion.target();
        if (NextStep.ONBOARDING.equals(target)) {
            sentences.add(SET_UP);
            buttons.add(suggestion);
        } else if (NextStep.RECOMMENDATIONS.equals(target)) {
            sentences.add(SEE_CAREERS);
            buttons.add(NextStep.say(ExplorationFlow.RECOMMEND));
        } else if (profileFlow) {
            // the profile may have changed, and the careers shown before were ranked from the old one
            sentences.add(SEE_AGAIN);
            buttons.add(NextStep.say(ExplorationFlow.RECOMMEND));
        } else if (suggestion == null) {
            sentences.add(ALL_DONE);
            buttons.add(NextStep.open(NextStep.RECOMMENDATIONS, "See my recommendations", null));
        } else {
            boolean review = NextStep.CV_REVIEW.equals(target);
            String prefix = review ? NextStepSuggestion.REVIEW_FOR : NextStepSuggestion.PRACTISE_FOR;
            String title = suggestion.label().startsWith(prefix) ? suggestion.label().substring(prefix.length()) : suggestion.label();
            sentences.add(String.format(review ? REVIEW_CV : PRACTISE, title));
            buttons.add(suggestion);
        }
        if (ExplorationFlow.NAME.equals(endedFlow)) {
            buttons.add(NextStep.start(NextStep.EXPLORATION, EXPLORE_AGAIN));
        }
        String suggested = suggestion == null ? null : suggestion.careerId();
        if (focusTitle != null && !focusCareerId.equals(suggested)) {
            sentences.add(String.format(ALSO, focusTitle));
            buttons.add(NextStep.open(NextStep.CV_REVIEW, "Review my CV for " + focusTitle, focusCareerId));
            buttons.add(NextStep.open(NextStep.INTERVIEW, "Practise an interview for " + focusTitle, focusCareerId));
        }
        String text = String.join(" ", sentences) + "\n\n" + CLOSING;
        return new Composed(text, List.copyOf(buttons.size() <= NextSteps.MAX ? buttons : buttons.subList(0, NextSteps.MAX)));
    }
}
