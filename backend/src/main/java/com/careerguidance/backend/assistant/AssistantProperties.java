package com.careerguidance.backend.assistant;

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
 * @param intent item U1: intent detection
 * @param entities item U2: the careers, skills and places a message names
 * @param notCovered item T2: the reply to a question the knowledge base does not cover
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
 * @param clarify item U4: asking which career a question means
 * @param onboarding item G1: matching a student's own words to the skills careers require
 */
@ConfigurationProperties("app.assistant")
public record AssistantProperties(@DefaultValue IntentSettings intent, @DefaultValue EntitySettings entities,
        @DefaultValue NotCovered notCovered, @DefaultValue StudentBlock studentBlock, @DefaultValue Memory memory,
        @DefaultValue Summary summary, @DefaultValue Prompt prompt, @DefaultValue Streaming streaming,
        @DefaultValue Answer answer, @DefaultValue Citations citations, @DefaultValue SupportCheck supportCheck,
        @DefaultValue Tools tools, @DefaultValue Background background, @DefaultValue Clarify clarify,
        @DefaultValue Onboarding onboarding) {

    /**
     * @param enabled off, every message is a plain question (today's behaviour)
     * @param minSimilarity the nearest centroid's cosine similarity must reach this
     * @param margin and exceed the runner-up's by at least this much. Both are set from a leave-one-out run of the
     *        example phrases against the frozen encoder (design record, Part 16) and re-set at the settings freeze
     * @param examplesFile the phrases and rules, relative to the datasets folder
     * @param preload embed the phrases when the backend starts, on its own thread, instead of at the first message
     */
    public record IntentSettings(@DefaultValue("true") boolean enabled, @DefaultValue("0.60") double minSimilarity,
            @DefaultValue("0.04") double margin,
            @DefaultValue("assistant/intent-examples.json") String examplesFile,
            @DefaultValue("true") boolean preload) {
    }

    /**
     * @param enabled off, a message names nothing and a career in focus is never added to a search
     * @param aliasesFile the other names for each career, relative to the datasets folder
     */
    public record EntitySettings(@DefaultValue("true") boolean enabled,
            @DefaultValue("assistant/career-aliases.json") String aliasesFile) {
    }

    /**
     * @param nearMissMargin a topic counts as nearest to an uncovered question when a passage of it came within this
     *        much of the similarity threshold. Provisional; set at the settings freeze
     */
    public record NotCovered(@DefaultValue("0.05") double nearMissMargin) {
    }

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

    /**
     * @param maxTokens over this, blocks are dropped lowest priority first; set at the settings freeze
     * @param carryPassages earlier turns are shown to the model with their passages, so each prompt extends the last
     *        and Ollama reads only what is new (Decision 65). Off, the last {@code generation.history-exchanges}
     *        turns are carried as questions and answers alone
     * @param carriedExchanges the most earlier turns carried
     * @param carryStep how many go at once when there are more, so the prompt's start changes once in this many turns
     */
    public record Prompt(@DefaultValue("7000") int maxTokens, @DefaultValue("true") boolean carryPassages,
            @DefaultValue("6") int carriedExchanges, @DefaultValue("3") int carryStep) {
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

    /**
     * @param enabled off, an ambiguous question goes to the model as it always did
     * @param margin the career profiles of the passages within this much of the best passage's similarity count as equally
     *        near; two or more of them make the question ambiguous. Provisional; set at the settings freeze
     * @param maxOptions the most careers offered as choices
     */
    public record Clarify(@DefaultValue("true") boolean enabled, @DefaultValue("0.03") double margin,
            @DefaultValue("3") int maxOptions) {
    }

    /**
     * @param skillMatch a phrase the student typed is read as a skill of the dataset when its embedding is at least this
     *        near the skill's. Provisional; set at the settings freeze
     */
    public record Onboarding(@DefaultValue("0.70") double skillMatch) {
    }
}
