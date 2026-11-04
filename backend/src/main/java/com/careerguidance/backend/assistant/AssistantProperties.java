package com.careerguidance.backend.assistant;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The assistant's settings (Decision 64; design record Part 9). Every capability is a setting, so a change of compute
 * is a settings change and a decision entry, not a rebuild (Part 8). Each group is read by the item named on it; a
 * group whose item is not built yet is bound here so that a mistyped key fails at start-up instead of being ignored,
 * and so the later item finds its setting waiting. Values the design leaves "to the freeze" are provisional. The
 * settings of the remaining understanding items (clarifying, retrieval) are added with U4 and K1 to K4,
 * because their values come from the data.
 *
 * @param screen the guidance turn's first step (Decision 92(h)): distress, pay and the injection tripwires
 * @param entities the careers dataset's other names for each career, with which a tool checks a career the model names (M-14)
 * @param studentBlock items P1, P2: the profile and module activity the prompt carries for tailoring
 * @param memory items M2, M3: what the assistant remembers across conversations, with consent
 * @param summary item M1: the rolling summary that replaces the hard cut of old exchanges
 * @param prompt section 3.4: the whole-prompt ceiling
 * @param streaming item B4: Server-Sent Events
 * @param answer the cap on a guidance answer (Decision 92(l))
 * @param citations item T1
 * @param supportCheck item T3
 * @param tools the guidance turn's tool loop (Decision 92(a))
 * @param background section 3.8: background jobs
 * @param versions E3 (Decision 100(i)): how many versions one message may have
 */
@ConfigurationProperties("app.assistant")
public record AssistantProperties(@DefaultValue Screen screen, @DefaultValue EntitySettings entities,
        @DefaultValue StudentBlock studentBlock, @DefaultValue Memory memory,
        @DefaultValue Summary summary, @DefaultValue Prompt prompt, @DefaultValue Streaming streaming,
        @DefaultValue Answer answer, @DefaultValue Citations citations, @DefaultValue SupportCheck supportCheck,
        @DefaultValue Tools tools, @DefaultValue Background background, @DefaultValue Versions versions) {

    /** @param rulesFile the distress, pay and tripwire patterns, relative to the datasets folder */
    public record Screen(@DefaultValue("assistant/screen-rules.json") String rulesFile) {
    }

    /** @param aliasesFile the other names for each career, relative to the datasets folder */
    public record EntitySettings(@DefaultValue("assistant/career-aliases.json") String aliasesFile) {
    }

    /**
     * @param maxTokens the block's cap, in estimated tokens (about 1.7 a word); 80 was the slow model's (plan M-09), and the
     *        block's parts fit in 400 with room
     */
    public record StudentBlock(@DefaultValue("true") boolean enabled, @DefaultValue("400") int maxTokens) {
    }

    /**
     * @param enabled off, nothing is remembered across conversations and the panel says memory is unavailable; on, each student
     *        still has their own switch (Decision 80(b))
     * @param maxTokens the memory block's cap in the prompt, in estimated tokens: the core, the items nearest the first message and
     *        the last conversation's summary (v2 plan 6.9's "about 800"; plan M-09 and M-25)
     * @param extraction {@code quiet}: once a conversation has gone quiet, a background job summarises it, proposes items the student
     *        must keep and writes "Welcome back" (Decision 93); {@code off}: none of that
     * @param quietAfter how long after its last message a conversation counts as quiet
     * @param maxReadTokens the most of a conversation the background job reads at once, newest first, in estimated tokens
     * @param digestEvery how often quiet conversations are looked for (read by {@link ConversationDigest}'s schedule)
     */
    public record Memory(@DefaultValue("true") boolean enabled, @DefaultValue("800") int maxTokens,
            @DefaultValue("quiet") String extraction, @DefaultValue("30m") java.time.Duration quietAfter,
            @DefaultValue("12000") int maxReadTokens, @DefaultValue("5m") java.time.Duration digestEvery) {

        public Memory {
            if (!"off".equals(extraction) && !"quiet".equals(extraction)) {
                throw new IllegalStateException("app.assistant.memory.extraction must be off or quiet.");
            }
        }

        /** Whether quiet conversations are read for items, a summary and a greeting (v2 plan 6.9). */
        public boolean extracting() {
            return enabled && "quiet".equals(extraction);
        }
    }

    /**
     * @param mode {@code on} (written when a prompt first leaves turns out, Decision 92(c)) or {@code off}; {@code idle}, version
     *        1's word for on, is still read as on
     * @param maxTokens the summary's cap, in tokens: the most the summariser may write
     * @param verbatimExchanges how many recent exchanges stay word for word beside the summary when earlier turns are not carried
     *        with their passages; with {@code prompt.carry-passages} on, Decision 65's sawtooth decides, and the summary covers
     *        the turns it drops (Decision 80(c))
     */
    public record Summary(@DefaultValue("on") String mode, @DefaultValue("300") int maxTokens,
            @DefaultValue("2") int verbatimExchanges) {

        public Summary {
            if (!"off".equals(mode) && !"on".equals(mode) && !"idle".equals(mode)) {
                throw new IllegalStateException("app.assistant.summary.mode must be on or off.");
            }
        }

        public boolean on() {
            return "on".equals(mode) || "idle".equals(mode);
        }
    }

    /**
     * @param historyTokens the most a guidance turn's earlier turns may take in its prompt, estimated (Decision 92(c); v2 plan 6.5,
     *        about 24,000); past it the oldest go together
     * @param keepAfterDrop the share of {@code historyTokens} the earlier turns are cut down to when they pass it, so the start of
     *        the prompt changes once in a while and not every turn
     * @param carryPassages for the flows that keep Decision 65's prompt (interview practice, a conversation about a CV review): earlier turns are shown to the model with their passages, so each prompt extends the last
     *        and Ollama reads only what is new (Decision 65). Off, the last {@code generation.history-exchanges}
     *        turns are carried as questions and answers alone
     * @param carriedExchanges the most earlier turns carried
     * @param carryStep how many go at once when there are more, so the prompt's start changes once in this many turns
     */
    public record Prompt(@DefaultValue("24000") int historyTokens, @DefaultValue("0.5") double keepAfterDrop,
            @DefaultValue("true") boolean carryPassages, @DefaultValue("6") int carriedExchanges, @DefaultValue("3") int carryStep) {

        public Prompt {
            if (historyTokens < 1000 || keepAfterDrop <= 0 || keepAfterDrop >= 1) {
                throw new IllegalStateException("app.assistant.prompt: history-tokens must be at least 1000 and keep-after-drop "
                        + "between 0 and 1.");
            }
        }
    }

    public record Streaming(@DefaultValue("true") boolean enabled) {
    }

    /**
     * @param maxTokens the most one round of a guidance turn may write (v2 plan 6.5: about 1,200, in place of Decision 48(c)'s 180).
     *        Thinking, when a use turns it on, is paid for out of the same cap (gotcha T39), so raise this with it
     */
    public record Answer(@DefaultValue("1200") int maxTokens) {

        public Answer {
            if (maxTokens < 100) {
                throw new IllegalStateException("app.assistant.answer.max-tokens must be at least 100.");
            }
        }
    }

    public record Citations(@DefaultValue("true") boolean enabled) {
    }

    public record SupportCheck(@DefaultValue("true") boolean enabled) {
    }

    /** @param maxRounds the most rounds of tool calls a guidance turn may make before it must answer (v2 plan 6.5: 4) */
    public record Tools(@DefaultValue("4") int maxRounds) {

        public Tools {
            if (maxRounds < 1) {
                throw new IllegalStateException("app.assistant.tools.max-rounds must be at least 1.");
            }
        }
    }

    /** @param enabled off, no background job runs: no note is extracted */
    public record Background(@DefaultValue("true") boolean enabled) {
    }

    /**
     * @param max the most versions one message may have, the first included: each edit or regeneration is a full turn, so this bounds
     *        what one message can spend (E3 plan §5.12)
     */
    public record Versions(@DefaultValue("10") int max) {

        public Versions {
            if (max < 1) {
                throw new IllegalStateException("app.assistant.versions.max must be at least 1.");
            }
        }
    }

}
