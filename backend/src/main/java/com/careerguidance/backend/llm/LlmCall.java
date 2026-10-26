package com.careerguidance.backend.llm;

import java.util.function.Supplier;

/**
 * Who a call to the model is for and what it is for, carried on the calling thread so that the many places that generate
 * text need not each pass them down to the client. The client reads it to choose the model for the use, to charge the
 * student's daily budget and to write the {@code llm_usage} row. Outside any scope a call counts as an anonymous chat call.
 */
public final class LlmCall {

    /** @param userId the student the call is for, or null for a call that belongs to nobody */
    public record Scope(LlmUse use, Long userId) {
    }

    private static final Scope DEFAULT = new Scope(LlmUse.CHAT, null);
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private LlmCall() {
    }

    public static Scope current() {
        Scope scope = CURRENT.get();
        return scope == null ? DEFAULT : scope;
    }

    /** Runs {@code work} with every model call on this thread counted as {@code use} for {@code userId}. */
    public static <T> T as(LlmUse use, Long userId, Supplier<T> work) {
        Scope before = CURRENT.get();
        CURRENT.set(new Scope(use, userId));
        try {
            return work.get();
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }
}
