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
 * @param onboarding item G1: matching a student's own words to the skills careers require
 * @param interview item G3: the practice interview's length, caps and passages (Decision 69(c))
 */
@ConfigurationProperties("app.assistant")
public record AssistantProperties(@DefaultValue Screen screen, @DefaultValue EntitySettings entities,
        @DefaultValue StudentBlock studentBlock, @DefaultValue Memory memory,
        @DefaultValue Summary summary, @DefaultValue Prompt prompt, @DefaultValue Streaming streaming,
        @DefaultValue Answer answer, @DefaultValue Citations citations, @DefaultValue SupportCheck supportCheck,
        @DefaultValue Tools tools, @DefaultValue Background background,
        @DefaultValue Onboarding onboarding, @DefaultValue Interview interview) {

    /**
     * Checked as the backend starts, so a setting that would break a session fails at once (Decision 69(c)): the first answer
     * of an interview is sent with the passages, which are never sent again, so it and its reply must stay in the window for the
     * whole session; and the passages are carried only when carrying is on.
     */
    public AssistantProperties {
        if (interview != null && prompt != null) {
            if (interview.questions() > prompt.carriedExchanges()) {
                throw new IllegalStateException("app.assistant.interview.questions (" + interview.questions() + ") must be no more "
                        + "than app.assistant.prompt.carried-exchanges (" + prompt.carriedExchanges() + "): the first answer and "
                        + "its passages must not leave the prompt during a session.");
            }
            if (!prompt.carryPassages()) {
                throw new IllegalStateException("app.assistant.prompt.carry-passages must be on: an interview's passages are "
                        + "sent once, with the first answer, and carried after it.");
            }
        }
    }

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
     * @param skillMatch a phrase the student typed is read as a skill of the dataset when its embedding is at least this
     *        near the skill's. Provisional; set at the settings freeze
     */
    public record Onboarding(@DefaultValue("0.70") double skillMatch) {
    }

    /**
     * @param questions the planned number of questions, a follow-up counting as one (FR-06's configured length; Decision 69(c)
     *        starts at 5). It must be no more than {@code prompt.carried-exchanges}
     * @param maxTokens the cap on one reply; the longest in the look was 87 tokens and the label must not be cut off (240 on the
     *        slow model, 500 since plan M-07)
     * @param maxAnswerChars the longest answer accepted (about 200 words, some 12 s of reading on the server); a longer one is
     *        refused before anything is generated. All provisional until the freeze
     * @param sections the passages shown once with the first answer, each {@code document#section-slug}; {@code {profile}}
     *        stands for the career's own profile document
     */
    public record Interview(@DefaultValue("5") int questions, @DefaultValue("500") int maxTokens,
            @DefaultValue("1200") int maxAnswerChars, List<String> sections, List<String> plan, Map<String, List<String>> methods) {

        /** In a section key, the career's profile document: {@code profile-c014} for C014. */
        public static final String PROFILE = "{profile}";

        /** Read with the first answer: the career itself and the common questions. A method's passages are read when it is first used. */
        static final List<String> STARTING = List.of(PROFILE + "#what-this-career-is", PROFILE + "#skills-the-work-draws-on",
                "common-interview-questions#questions-about-your-work-history",
                "common-interview-questions#questions-about-your-strengths");

        /** The kinds of question in order (Decision 74); a session longer than the plan goes round it again. */
        static final List<String> STARTING_PLAN = List.of("INTRODUCTION", "EXAMPLE", "STRENGTHS", "EXAMPLE", "EXAMPLE");

        /** For each method (by {@link com.careerguidance.backend.conversation.InterviewMethods.Method#key()}), the passages that teach it. */
        static final Map<String, List<String>> STARTING_METHODS = Map.of(
                "star", List.of("star-method#what-star-stands-for", "star-method#how-to-use-it"),
                "car", List.of("car-method#what-the-three-parts-mean", "car-method#choosing-and-shaping-examples"),
                "present-past-future", List.of("present-past-future-method#the-three-parts",
                        "present-past-future-method#length-and-delivery"),
                "strength-evidence-value", List.of("strengths-question-method#the-three-steps",
                        "strengths-question-method#mistakes-to-avoid"));

        public Interview {
            if (questions < 1 || maxTokens < 1 || maxAnswerChars < 1) {
                throw new IllegalStateException("app.assistant.interview: questions, max-tokens and max-answer-chars must be "
                        + "at least 1.");
            }
            sections = sections == null || sections.isEmpty() ? STARTING : List.copyOf(sections);
            plan = plan == null || plan.isEmpty() ? STARTING_PLAN : List.copyOf(plan);
            for (String kind : plan) {
                if (com.careerguidance.backend.conversation.InterviewMethods.Type.of(kind, null) == null) {
                    throw new IllegalStateException("app.assistant.interview.plan: " + kind + " is not a kind of question; use "
                            + "INTRODUCTION, EXAMPLE or STRENGTHS.");
                }
            }
            Map<String, List<String>> merged = new java.util.LinkedHashMap<>(STARTING_METHODS);
            if (methods != null) {
                methods.forEach((key, keys) -> {
                    if (keys != null && !keys.isEmpty()) {
                        merged.put(key, List.copyOf(keys));
                    }
                });
            }
            methods = Map.copyOf(merged);
        }

        /** The plan as kinds of question. */
        public List<com.careerguidance.backend.conversation.InterviewMethods.Type> planTypes() {
            return plan.stream().map(kind -> com.careerguidance.backend.conversation.InterviewMethods.Type.of(kind, null)).toList();
        }

        /** The passages that teach a method; none if the setting names none for it. */
        public List<String> methodSections(com.careerguidance.backend.conversation.InterviewMethods.Method method) {
            return methods.getOrDefault(method.key(), List.of());
        }
    }
}
