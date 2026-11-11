package com.careerguidance.backend.llm;

/**
 * What a call to the hosted model is for (v2 plan 6.1). Each use has its own model setting, so one can move to a
 * cheaper or faster model without the others, and each use is recorded under its own name in {@code llm_usage}.
 */
public enum LlmUse {
    /** A chat answer. */
    CHAT("chat"),
    /** A CV review, and later CV coaching. */
    COACHING("coaching"),
    /** An interview question or its feedback. */
    INTERVIEW("interview"),
    /** Jobs no student waits for: summaries and memory extraction. */
    BACKGROUND("background"),
    /** The interest check's adaptive questions and the facets they end in (Decision 95). */
    INTEREST("interest"),
    /** A recommended career's "Why this might suit you" and "What it would take", and the optional re-order (Decision 94). */
    RECOMMEND("recommend"),
    /** A conversation's short title, written once after its first answer (Decision 139). */
    TITLE("title");

    private final String label;

    LlmUse(String label) {
        this.label = label;
    }

    /** The value stored in {@code llm_usage.use}. */
    public String label() {
        return label;
    }
}
