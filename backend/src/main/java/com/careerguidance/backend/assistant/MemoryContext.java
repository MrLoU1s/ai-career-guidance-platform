package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * The memory block of the prompt (item M3; Decision 80(e)): the student's notes, most recent first, within a token budget.
 * The notes are chosen once, at a conversation's first turn with memory on, and recorded by identifier in its state; every
 * later turn renders those notes in the same order, so the prompt keeps extending the last (Decision 65). A note deleted since,
 * or memory switched off, is simply left out. A pending suggestion (item M2) is never chosen.
 *
 * <p>Everything is read for the one {@code userId} the turn carries, which comes from the token: no student's notes can reach
 * another student's prompt (design record 3.9). Note text sits in the prompt as data, cleaned like the student block.
 */
@Component
public class MemoryContext {

    private final MemoryStore memory;
    private final int maxTokens;

    public MemoryContext(MemoryStore memory, AssistantProperties settings) {
        this.memory = memory;
        this.maxTokens = settings.memory().maxTokens();
    }

    /**
     * The state with this conversation's notes chosen, if they are not chosen yet and memory is on for the student; otherwise
     * the state as it is. A practice interview carries no notes.
     */
    public ConversationState choose(long userId, ConversationState state) {
        if (state.memoryIds() != null || InterviewFlow.NAME.equals(state.flow()) || !memory.enabled(userId)) {
            return state;
        }
        return state.withMemory(fitting(memory.usable(userId), maxTokens).stream().map(Memory::id).toList());
    }

    /** The block for the notes the state names, or null for none. */
    public String blockFor(long userId, ConversationState state) {
        if (state.memoryIds() == null || state.memoryIds().isEmpty() || InterviewFlow.NAME.equals(state.flow())) {
            return null;
        }
        return render(memory.usableByIds(userId, state.memoryIds()));
    }

    /** The notes, newest first, that fit the budget together; a note that would overflow it ends the list. */
    static List<Memory> fitting(List<Memory> notes, int maxTokens) {
        List<Memory> chosen = new ArrayList<>();
        for (Memory note : notes) {
            if (!note.usable()) {
                continue;
            }
            List<Memory> candidate = new ArrayList<>(chosen);
            candidate.add(note);
            if (StudentContext.estimatedTokens(render(candidate)) > maxTokens) {
                break;
            }
            chosen.add(note);
        }
        return chosen;
    }

    /** One line a note; the student's own words are marked as theirs. Null when there is nothing to show. */
    static String render(List<Memory> notes) {
        List<String> lines = new ArrayList<>();
        for (Memory note : notes) {
            String text = MemoryStore.clean(note.content());
            if (text.isEmpty()) {
                continue;
            }
            lines.add(note.kind() == Memory.Kind.STATED ? "- The student said: " + text : "- " + text);
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }
}
