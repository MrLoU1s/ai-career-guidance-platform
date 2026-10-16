package com.careerguidance.backend.assistant;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The assistant's settings (Decision 64; design record Part 9). Every capability is a setting, so a change of compute
 * is a settings change and a decision entry, not a rebuild (Part 8). Each group is read by the item named on it; a
 * group whose item is not built yet is bound here so that a mistyped key fails at start-up instead of being ignored,
 * and so the later item finds its setting waiting. Values the design leaves "to the freeze" are provisional. The
 * settings of the understanding stage (intent, entities, clarifying, retrieval) are added with items U1 to U4 and K1
 * to K4, because their values come from the example phrases and the data.
 *
 * @param studentBlock items P1, P2: the profile and module activity the prompt carries for tailoring
 * @param memory items M2, M3: what the assistant remembers across conversations, with consent
 * @param summary item M1: the rolling summary that replaces the hard cut of old exchanges
 * @param prompt section 3.4: the whole-prompt ceiling
 * @param streaming item B4: Server-Sent Events
 * @param answer item X2: the answer length per mode
 * @param citations item T1
 * @param supportCheck item T3
 * @param tools section 3.5: who chooses a tool
 * @param background section 3.8: idle-time jobs
 */
@ConfigurationProperties("app.assistant")
public record AssistantProperties(@DefaultValue StudentBlock studentBlock, @DefaultValue Memory memory,
        @DefaultValue Summary summary, @DefaultValue Prompt prompt, @DefaultValue Streaming streaming,
        @DefaultValue Answer answer, @DefaultValue Citations citations, @DefaultValue SupportCheck supportCheck,
        @DefaultValue Tools tools, @DefaultValue Background background) {

    /** @param maxTokens the block's cap, in estimated tokens (about 1.7 a word) */
    public record StudentBlock(@DefaultValue("true") boolean enabled, @DefaultValue("80") int maxTokens) {
    }

    /**
     * @param extraction {@code off} on this server (M2 costs a model call); {@code idle} runs it in idle time
     */
    public record Memory(@DefaultValue("true") boolean enabled, @DefaultValue("80") int maxTokens,
            @DefaultValue("off") String extraction) {
    }

    /**
     * @param mode {@code idle} (a background job) or {@code off} (the state carries the context)
     * @param verbatimExchanges how many recent exchanges stay word for word beside the summary
     */
    public record Summary(@DefaultValue("idle") String mode, @DefaultValue("120") int maxTokens,
            @DefaultValue("2") int verbatimExchanges) {
    }

    /** @param maxTokens over this, blocks are dropped lowest priority first; set at the settings freeze */
    public record Prompt(@DefaultValue("7000") int maxTokens) {
    }

    public record Streaming(@DefaultValue("true") boolean enabled) {
    }

    /**
     * @param shortMaxTokens the default answer's cap (Decision 48(c)'s 180)
     * @param moreMaxTokens the cap after "Tell me more"; both are chosen at the settings freeze
     */
    public record Answer(@DefaultValue("180") int shortMaxTokens, @DefaultValue("400") int moreMaxTokens) {
    }

    public record Citations(@DefaultValue("true") boolean enabled) {
    }

    public record SupportCheck(@DefaultValue("true") boolean enabled) {
    }

    /** @param nativeCalling the model chooses tools itself; two calls per tool turn, so off on this server */
    public record Tools(@DefaultValue("false") boolean nativeCalling) {
    }

    public record Background(@DefaultValue("true") boolean enabled) {
    }
}
