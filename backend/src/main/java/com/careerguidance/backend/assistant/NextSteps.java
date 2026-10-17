package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.List;

/**
 * Chooses the buttons under an answer (item A2): at most three, from the intent, the career the conversation is about, and
 * nothing else. No model call and no scoring; the rules are the list below, in this order. A plain question with no career
 * in focus gets none, so a button always means something.
 *
 * <ol>
 * <li>"Tell me more", first, under an answer that was built from passages, kept a marker and was not itself a "Tell me
 *     more" answer (item X2; Decision 66(g) as Decision 67 changed it);</li>
 * <li>a message about getting career recommendations: {@code See my recommendations};</li>
 * <li>a message about the student's CV: {@code Review my CV}, for the career in focus if there is one;</li>
 * <li>a message about the profile, or about not knowing what to do: {@code Open my profile};</li>
 * <li>a career in focus, when none of the above already opens the CV review: {@code Review my CV for <career>}.</li>
 * </ol>
 * Interview practice and comparing careers join when those modules exist (items G3 and A1c). A student in distress gets no
 * buttons at all.
 */
public final class NextSteps {

    static final int MAX = 3;

    private NextSteps() {
    }

    /**
     * @param intent what the message was about, as found (a voted intent is only ever offered, never acted on)
     * @param focusCareerId the career the conversation is about after this turn, or null
     * @param focusTitle its title, or null
     */
    public static List<NextStep> choose(Intent intent, String focusCareerId, String focusTitle) {
        return choose(intent, focusCareerId, focusTitle, false);
    }

    /** @param offerMore whether "Tell me more" may follow this answer; the caller knows what the answer was built from */
    public static List<NextStep> choose(Intent intent, String focusCareerId, String focusTitle, boolean offerMore) {
        if (intent == Intent.DISTRESS) {
            return List.of();
        }
        List<NextStep> steps = new ArrayList<>();
        if (offerMore) {
            steps.add(NextStep.more());
        }
        boolean reviewOffered = false;
        switch (intent) {
            case RECOMMEND -> steps.add(NextStep.open(NextStep.RECOMMENDATIONS, "See my recommendations", null));
            case CV_HELP -> {
                steps.add(focusTitle == null ? NextStep.open(NextStep.CV_REVIEW, "Review my CV", null)
                        : NextStep.open(NextStep.CV_REVIEW, "Review my CV for " + focusTitle, focusCareerId));
                reviewOffered = true;
            }
            case PROFILE_BUILD, PROFILE_UPDATE, EXPLORE -> steps.add(NextStep.open(NextStep.PROFILE, "Open my profile", null));
            default -> {
            }
        }
        if (!reviewOffered && focusTitle != null) {
            steps.add(NextStep.open(NextStep.CV_REVIEW, "Review my CV for " + focusTitle, focusCareerId));
        }
        return steps.size() <= MAX ? steps : steps.subList(0, MAX);
    }
}
