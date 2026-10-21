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
 * @param exploration item G2: the sections each answer's passage is chosen from (Decision 69(b))
 * @param interview item G3: the practice interview's length, caps and passages (Decision 69(c))
 */
@ConfigurationProperties("app.assistant")
public record AssistantProperties(@DefaultValue IntentSettings intent, @DefaultValue EntitySettings entities,
        @DefaultValue NotCovered notCovered, @DefaultValue StudentBlock studentBlock, @DefaultValue Memory memory,
        @DefaultValue Summary summary, @DefaultValue Prompt prompt, @DefaultValue Streaming streaming,
        @DefaultValue Answer answer, @DefaultValue Citations citations, @DefaultValue SupportCheck supportCheck,
        @DefaultValue Tools tools, @DefaultValue Background background, @DefaultValue Clarify clarify,
        @DefaultValue Onboarding onboarding, @DefaultValue Exploration exploration, @DefaultValue Interview interview) {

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
     * @param enabled off, nothing is remembered across conversations and the panel says memory is unavailable; on, each student
     *        still has their own switch (Decision 80(b))
     * @param maxTokens the memory block's cap in the prompt, in estimated tokens (about 1.7 a word)
     * @param extraction {@code off} on this server (M2 costs a model call); {@code idle} runs it in idle time
     */
    public record Memory(@DefaultValue("true") boolean enabled, @DefaultValue("80") int maxTokens,
            @DefaultValue("off") String extraction) {

        public Memory {
            if (!"off".equals(extraction) && !"idle".equals(extraction)) {
                throw new IllegalStateException("app.assistant.memory.extraction must be off or idle.");
            }
        }

        /** Whether extracted notes are proposed in idle time (item M2). */
        public boolean extracting() {
            return enabled && "idle".equals(extraction);
        }
    }

    /**
     * @param mode {@code idle} (a background job) or {@code off} (the state carries the context)
     * @param maxTokens the summary's cap, in tokens: the most the summariser may write
     * @param verbatimExchanges how many recent exchanges stay word for word beside the summary when earlier turns are not carried
     *        with their passages; with {@code prompt.carry-passages} on, Decision 65's sawtooth decides, and the summary covers
     *        the turns it drops (Decision 80(c))
     */
    public record Summary(@DefaultValue("idle") String mode, @DefaultValue("120") int maxTokens,
            @DefaultValue("2") int verbatimExchanges) {

        public Summary {
            if (!"off".equals(mode) && !"idle".equals(mode)) {
                throw new IllegalStateException("app.assistant.summary.mode must be off or idle.");
            }
        }

        public boolean on() {
            return "idle".equals(mode);
        }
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

    /**
     * @param enabled off, no idle-time job runs: no summary is written and no note is extracted
     * @param pause how long the worker waits before looking again when the model is busy
     */
    public record Background(@DefaultValue("true") boolean enabled, @DefaultValue("5s") java.time.Duration pause) {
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

    /**
     * @param sections for each step of the exploration ({@code interests}, {@code confidence}, {@code expectations},
     *        {@code limits}), the sections its passage is chosen from, each a key {@code document#section-slug}. Where a step
     *        lists several, the passage nearest to its question and the student's answer is taken. The starting lists are
     *        Decision 69(b)'s, from the real-model look; set at the settings freeze
     */
    public record Exploration(Map<String, List<String>> sections) {

        public static final List<String> STEPS = List.of("interests", "confidence", "expectations", "limits");

        static final Map<String, List<String>> STARTING = Map.of(
                "interests", List.of("career-capability-and-reflection#building-and-developing-your-self-concept"),
                "confidence", List.of("career-capability-and-reflection#recognising-you-have-a-right-to-a-career",
                        "career-power-and-strategy#exercising-agency-and-mobility"),
                "expectations", List.of(
                        "career-structures-and-opportunities#understanding-the-possibilities-for-decent-work-and-entrepreneurship"),
                "limits", List.of("career-context-and-culture#being-part-of-a-family",
                        "career-context-and-culture#living-in-spaces-and-places",
                        "career-context-and-culture#being-part-of-a-community",
                        "career-structures-and-opportunities#dealing-with-gendered-expectations-and-inequalities",
                        "career-power-and-strategy#exercising-agency-and-mobility"));

        public Exploration {
            sections = sections == null || sections.isEmpty() ? STARTING : Map.copyOf(sections);
            for (String step : STEPS) {
                if (sections.get(step) == null || sections.get(step).isEmpty()) {
                    throw new IllegalStateException("app.assistant.exploration.sections." + step + " must name at least one "
                            + "section, as document#section-slug.");
                }
            }
        }
    }

    /**
     * @param questions the planned number of questions, a follow-up counting as one (FR-06's configured length; Decision 69(c)
     *        starts at 5). It must be no more than {@code prompt.carried-exchanges}
     * @param maxTokens the cap on one reply; the longest in the look was 87 tokens and the label must not be cut off
     * @param maxAnswerChars the longest answer accepted (about 200 words, some 12 s of reading on the server); a longer one is
     *        refused before anything is generated. All provisional until the freeze
     * @param sections the passages shown once with the first answer, each {@code document#section-slug}; {@code {profile}}
     *        stands for the career's own profile document
     */
    public record Interview(@DefaultValue("5") int questions, @DefaultValue("240") int maxTokens,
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
