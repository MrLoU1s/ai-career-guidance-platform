package com.careerguidance.backend.conversation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.llm.StopSignal;

/**
 * Which turn each student has running, so that their Stop reaches it (E3 plan §6). A student has at most one turn in flight (NFR-11),
 * so one entry per student is enough; the entry also names the conversation, so a Stop pressed in one conversation cannot stop an
 * answer in another. Held in memory: a turn lives no longer than the process that runs it, and a backend of more than one instance is
 * Decision 64(e)'s case for revisiting shared state.
 */
@Component
public class TurnStops {

    private record Running(long conversationId, AtomicBoolean stopped) {
    }

    private final Map<Long, Running> running = new ConcurrentHashMap<>();

    /** Runs a turn of {@code userId}'s in {@code conversationId}, which their Stop can reach while it runs. */
    public <T> T run(long userId, long conversationId, Supplier<T> turn) {
        Running entry = new Running(conversationId, new AtomicBoolean());
        if (running.putIfAbsent(userId, entry) != null) {
            // another turn of theirs is running: this one is refused by the generation guard, and must not take its Stop away
            return StopSignal.watching(() -> false, turn);
        }
        try {
            return StopSignal.watching(entry.stopped()::get, turn);
        } finally {
            running.remove(userId, entry);
        }
    }

    /** The student pressed Stop in {@code conversationId}: their running turn there, if any, is told to stop. */
    public boolean stop(long userId, long conversationId) {
        Running entry = running.get(userId);
        if (entry == null || entry.conversationId() != conversationId) {
            return false;
        }
        entry.stopped().set(true);
        return true;
    }
}
