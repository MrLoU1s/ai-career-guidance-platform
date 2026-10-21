package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * "Remember that I want to work in Mombasa" (item M3): a note in the student's own words, offered back as a card with Remember
 * and No and kept only when they press Remember, which calls {@code POST /api/memory}. The assistant never keeps it itself, the
 * same rule as a profile change (item A1e). Found by a rule, not by the intent vote, and answered with fixed text: no model call.
 *
 * <p>The card carries the words back to the student, so this is the one reply whose notes ({@code messages.meta}) hold the
 * student's own text; it is stored with the conversation and removed with it (FR-10).
 */
@Component
public class RememberRule {

    static final String OFFER = "I can remember that for next time. Nothing is kept unless you press Remember.";
    static final String SWITCHED_OFF = "Memory is switched off, so I can't keep notes between conversations. You can switch it "
            + "on from your Profile screen.";

    private static final Pattern ASKED = Pattern.compile(
            "^(?:please\\s+|can you\\s+|could you\\s+)?(?:remember|don'?t forget|do not forget)\\s+(?:that\\s+)?(.+?)[\\s.!?]*$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final MemoryStore memory;
    private final RetrievalRules rules;
    private final boolean available;

    public RememberRule(MemoryStore memory, RetrievalRules rules, AssistantProperties settings) {
        this.memory = memory;
        this.rules = rules;
        this.available = settings.memory().enabled();
    }

    /** The words to remember in a message that asks for it, or empty; at least two words, cleaned as a note is. */
    static Optional<String> asked(String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = ASKED.matcher(message.strip());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        String words = MemoryStore.clean(matcher.group(1));
        return words.split("\\s+").length < 2 ? Optional.empty() : Optional.of(words);
    }

    /** The offer for a message that asks to be remembered, or null for any other message (or with memory off on this server). */
    Reply offer(long userId, String message, ConversationState state) {
        if (!available || InterviewFlow.NAME.equals(state.flow())) {
            return null;
        }
        Optional<String> words = asked(message);
        if (words.isEmpty()) {
            return null;
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("tool", "remember");
        if (!memory.enabled(userId)) {
            meta.put("actions", List.of(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap()));
            return new Reply(SWITCHED_OFF, new Grounding(rules.kbVersion(), List.of()), meta, null);
        }
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("action", "REMEMBER");
        card.put("note", words.get());
        card.put("prompt", "Remember “" + words.get() + "”?");
        meta.put("cards", List.of(new Card(Card.CONFIRM, card).toMap()));
        meta.put("actions", List.of());
        return new Reply(OFFER, new Grounding(rules.kbVersion(), List.of()), meta, null);
    }
}
