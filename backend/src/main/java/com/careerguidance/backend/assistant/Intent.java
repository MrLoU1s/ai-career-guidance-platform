package com.careerguidance.backend.assistant;

/**
 * What a student's message is trying to achieve (design record, item U1). {@link #ASK} is the default: a question the
 * knowledge base answers, and what every message gets when no intent is clearly nearer than the rest. {@link #NEXT_STEP} is a
 * vague "what now?" (where-to-start plan, Phase 1), answered by rule from the student's progress.
 */
public enum Intent {
    ASK, RECOMMEND, CAREER_FACTS, COMPARE, PROFILE_UPDATE, PROFILE_BUILD, EXPLORE, CV_HELP, INTERVIEW, MEMORY, MORE,
    PAY_DEMAND, OUT_OF_SCOPE, SMALL_TALK, DISTRESS, NEXT_STEP
}
