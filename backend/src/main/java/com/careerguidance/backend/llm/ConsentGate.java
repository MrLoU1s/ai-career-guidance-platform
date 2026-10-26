package com.careerguidance.backend.llm;

/**
 * Nothing of a student's goes to the hosted model until they have agreed to the current consent statement (v2 plan 6.3: every
 * account is asked again). The check sits in front of the one door the text leaves through, so no feature can forget it.
 */
public interface ConsentGate {

    /** Throws {@link ConsentRequiredException} when this student has not agreed to the current statement. */
    void require(long userId);
}
