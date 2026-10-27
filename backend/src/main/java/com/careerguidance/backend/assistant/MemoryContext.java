package com.careerguidance.backend.assistant;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * The memory block of the prompt (v2 plan 6.9; Decision 93). At a conversation's first turn with memory on, it chooses:
 * <ul>
 * <li>the <b>core</b>, always: every kept goal, constraint and note, the latest decisions and the latest progress;</li>
 * <li>the kept items <b>closest in meaning</b> to the first message, by their embeddings;</li>
 * <li>the summary of the student's latest earlier conversation;</li>
 * </ul>
 * all within {@code app.assistant.memory.max-tokens}, and records them by identifier in the conversation's state. Every later turn
 * renders the same items in the same order, so the prompt keeps extending the last and the provider's cache holds (Decision 80(e),
 * kept for the same reason in version 2). The model reaches anything else through {@code recall_memory}. An item deleted since, or
 * memory switched off, is simply left out. A pending or retired item is never chosen: the store reads only kept ones.
 *
 * <p>Everything is read for the one {@code userId} the turn carries, which comes from the token: no student's items can reach
 * another student's prompt (design record 3.9). Item text sits in the prompt as data, cleaned so it cannot close the block.
 */
@Component
public class MemoryContext {

    private static final Logger log = LoggerFactory.getLogger(MemoryContext.class);

    /** The latest decisions and progress items in the core. */
    static final int CORE_DECISIONS = 3;
    static final int CORE_PROGRESS = 4;

    /** The most items chosen by meaning. */
    static final int NEAREST = 8;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
            .withZone(ZoneId.of("Africa/Nairobi"));

    private final MemoryStore memory;
    private final EmbeddingClient embeddings;
    private final int maxTokens;

    public MemoryContext(MemoryStore memory, EmbeddingClient embeddings, AssistantProperties settings) {
        this.memory = memory;
        this.embeddings = embeddings;
        this.maxTokens = settings.memory().maxTokens();
    }

    /**
     * The state with this conversation's items chosen, if they are not chosen yet and memory is on for the student; otherwise the
     * state as it is. A practice interview carries no memory.
     *
     * @param message the conversation's first message, by whose meaning the items beyond the core are chosen
     */
    public ConversationState choose(long userId, long conversationId, ConversationState state, String message) {
        if (state.memoryIds() != null || InterviewFlow.NAME.equals(state.flow()) || !memory.enabled(userId)) {
            return state;
        }
        List<Memory> kept = memory.usable(userId);
        List<Memory> core = core(kept);
        List<Memory> near = List.of();
        if (kept.size() > core.size() && message != null && !message.isBlank()) {
            try {
                near = memory.nearest(userId, embeddings.embed(List.of(message)).get(0), NEAREST,
                        core.stream().map(Memory::id).toList());
            } catch (RuntimeException e) {
                // the encoder is down: the core alone, and recall_memory can still be asked
                log.info("Memory chosen without recall by meaning: {}", e.getClass().getSimpleName());
            }
        }
        MemoryStore.Recap recap = memory.latestRecap(userId, conversationId).orElse(null);
        int budget = maxTokens;
        if (recap != null) {
            int recapTokens = StudentContext.estimatedTokens(recapLine(recap));
            if (recapTokens > maxTokens / 2) {
                recap = null;
            } else {
                budget -= recapTokens;
            }
        }
        List<Memory> candidates = new ArrayList<>(core);
        candidates.addAll(near);
        return state.withMemory(fitting(candidates, budget).stream().map(Memory::id).toList(),
                recap == null ? null : recap.conversationId());
    }

    /** The block for the items and summary the state names, or null for none. */
    public String blockFor(long userId, ConversationState state) {
        if (state.memoryIds() == null || InterviewFlow.NAME.equals(state.flow())) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        String items = render(memory.usableByIds(userId, state.memoryIds()));
        if (items != null) {
            lines.add(items);
        }
        if (state.recapFrom() != null) {
            memory.recap(userId, state.recapFrom()).ifPresent(recap -> lines.add(recapLine(recap)));
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /** The core: kept goals, constraints and notes, then the latest decisions and progress, in that order. */
    static List<Memory> core(List<Memory> kept) {
        Set<Memory> core = new LinkedHashSet<>();
        for (Memory.Kind kind : List.of(Memory.Kind.GOAL, Memory.Kind.CONSTRAINT, Memory.Kind.NOTE)) {
            kept.stream().filter(item -> item.usable() && item.kind() == kind).forEach(core::add);
        }
        kept.stream().filter(item -> item.usable() && item.kind() == Memory.Kind.DECISION).limit(CORE_DECISIONS).forEach(core::add);
        kept.stream().filter(item -> item.usable() && item.kind() == Memory.Kind.PROGRESS).limit(CORE_PROGRESS).forEach(core::add);
        return new ArrayList<>(core);
    }

    /** The items, in order, that fit the budget together; an item that would overflow it is skipped. */
    static List<Memory> fitting(List<Memory> items, int maxTokens) {
        List<Memory> chosen = new ArrayList<>();
        for (Memory item : items) {
            if (!item.usable()) {
                continue;
            }
            List<Memory> candidate = new ArrayList<>(chosen);
            candidate.add(item);
            String rendered = render(candidate);
            if (rendered != null && StudentContext.estimatedTokens(rendered) > maxTokens) {
                continue;
            }
            chosen.add(item);
        }
        return chosen;
    }

    /** One line an item, with its kind; the student's own words are marked as theirs. Null when there is nothing to show. */
    static String render(List<Memory> items) {
        List<String> lines = new ArrayList<>();
        for (Memory item : items) {
            String line = line(item);
            if (line != null) {
                lines.add(line);
            }
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /** One item as the model reads it, or null for an empty one. */
    static String line(Memory item) {
        String text = MemoryStore.clean(item.content());
        if (text.isEmpty()) {
            return null;
        }
        String label = item.kind().label();
        return item.source() == Memory.Source.STATED ? "- " + label + ", in the student's words: " + text
                : "- " + label + ": " + text;
    }

    static String recapLine(MemoryStore.Recap recap) {
        return "- Their last conversation, which began on " + DAY.format(recap.startedAt()) + ", in short: "
                + MemoryStore.clean(recap.content(), 1200);
    }
}
