package com.careerguidance.backend.llm;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The hosted model (Decision 90; v2 plan 6.1): any OpenAI-compatible chat-completions server, in practice Fireworks AI.
 *
 * @param baseUrl the server's root, without {@code /chat/completions}
 * @param apiKey secret; comes only from the environment (APP_LLM_API_KEY). Blank means no call can be made
 * @param models the model for each use, pinned to a dated snapshot where the provider offers one
 * @param reasoningEffort the thinking setting sent for each use: {@code none} switches thinking off (the capability check
 *        measured a median 1.3 s to the first token with it off, against 3.1 s on with it on), anything else is passed through
 * @param connectTimeout how long to wait for a connection before the model counts as unavailable
 * @param chatTimeout how long a chat, interview or background call may take
 * @param coachingTimeout how long a CV review may take
 * @param budget the daily token limits
 */
@ConfigurationProperties("app.llm")
public record LlmProperties(String baseUrl, String apiKey, Models models, Efforts reasoningEffort, Duration connectTimeout,
        Duration chatTimeout, Duration coachingTimeout, Budget budget) {

    /** @param title the model that titles a conversation (Decision 139); when not set, the background jobs' model */
    public record Models(String chat, String coaching, String interview, String background, String interest, String recommend,
            String title) {

        public Models(String chat, String coaching, String interview, String background, String interest, String recommend) {
            this(chat, coaching, interview, background, interest, recommend, null);
        }

        // two constructors: this is the one the settings are bound through
        @org.springframework.boot.context.properties.bind.ConstructorBinding
        public Models {
            title = title == null || title.isBlank() ? background : title;
        }
    }

    public record Efforts(String chat, String coaching, String interview, String background, String interest, String recommend,
            String title) {

        public Efforts(String chat, String coaching, String interview, String background, String interest, String recommend) {
            this(chat, coaching, interview, background, interest, recommend, null);
        }

        // two constructors: this is the one the settings are bound through
        @org.springframework.boot.context.properties.bind.ConstructorBinding
        public Efforts {
            title = title == null || title.isBlank() ? background : title;
        }
    }

    /**
     * @param perStudentDailyTokens tokens read plus tokens written, per student a day; a student who has reached it is
     *        refused with a plain message until tomorrow
     * @param globalDailyTokens the same across every student and every background job
     */
    public record Budget(long perStudentDailyTokens, long globalDailyTokens) {
    }

    public LlmProperties {
        if (baseUrl == null || baseUrl.isBlank() || models == null || reasoningEffort == null || connectTimeout == null
                || chatTimeout == null || coachingTimeout == null || budget == null) {
            throw new IllegalStateException("app.llm: base-url, models, reasoning-effort, the timeouts and the budget must be set.");
        }
        for (LlmUse use : LlmUse.values()) {
            String model = switch (use) {
                case CHAT -> models.chat();
                case COACHING -> models.coaching();
                case INTERVIEW -> models.interview();
                case BACKGROUND -> models.background();
                case INTEREST -> models.interest();
                case RECOMMEND -> models.recommend();
                case TITLE -> models.title();
            };
            if (model == null || model.isBlank()) {
                throw new IllegalStateException("app.llm.models." + use.label() + " is not set.");
            }
        }
        if (budget.perStudentDailyTokens() < 1 || budget.globalDailyTokens() < 1) {
            throw new IllegalStateException("app.llm.budget: both daily limits must be positive.");
        }
    }

    public String modelFor(LlmUse use) {
        return switch (use) {
            case CHAT -> models.chat();
            case COACHING -> models.coaching();
            case INTERVIEW -> models.interview();
            case BACKGROUND -> models.background();
            case INTEREST -> models.interest();
            case RECOMMEND -> models.recommend();
            case TITLE -> models.title();
        };
    }

    /** The thinking setting for a use, or null when none is configured (nothing is sent). */
    public String effortFor(LlmUse use) {
        String effort = switch (use) {
            case CHAT -> reasoningEffort.chat();
            case COACHING -> reasoningEffort.coaching();
            case INTERVIEW -> reasoningEffort.interview();
            case BACKGROUND -> reasoningEffort.background();
            case INTEREST -> reasoningEffort.interest();
            case RECOMMEND -> reasoningEffort.recommend();
            case TITLE -> reasoningEffort.title();
        };
        return effort == null || effort.isBlank() ? null : effort;
    }

    public Duration timeoutFor(LlmUse use) {
        return use == LlmUse.COACHING ? coachingTimeout : chatTimeout;
    }
}
