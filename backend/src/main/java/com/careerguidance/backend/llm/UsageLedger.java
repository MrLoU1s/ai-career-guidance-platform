package com.careerguidance.backend.llm;

import java.time.Clock;
import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The record of what the hosted model was asked and what it cost in tokens (v2 plan 6.1, item 1.5): one {@code llm_usage}
 * row for each call, with the day, the student or none, the use, the model and the tokens read, cached and written. No text
 * is stored. The same rows give each student's and the platform's tokens for the day, which is what the budgets compare.
 * A student's rows lose the link to the student when the account is deleted (the foreign key sets it null), so the cost
 * record outlives the person without describing them (DR-08).
 */
public class UsageLedger {

    private static final Logger log = LoggerFactory.getLogger(UsageLedger.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final LlmProperties.Budget budget;

    public UsageLedger(JdbcTemplate jdbc, Clock clock, LlmProperties.Budget budget) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.budget = budget;
    }

    /** Refuses, before any model call, a student or a platform whose tokens for today are already at the limit. */
    public void checkBudget(Long userId) {
        LocalDate day = LocalDate.now(clock);
        Long platform = jdbc.queryForObject(
                "SELECT COALESCE(SUM(tokens_in + tokens_out), 0) FROM llm_usage WHERE day = ?", Long.class, day);
        if (platform != null && platform >= budget.globalDailyTokens()) {
            log.warn("The platform's daily token budget is used up");
            throw BudgetReachedException.forPlatform();
        }
        if (userId != null) {
            Long student = jdbc.queryForObject(
                    "SELECT COALESCE(SUM(tokens_in + tokens_out), 0) FROM llm_usage WHERE day = ? AND user_id = ?", Long.class,
                    day, userId);
            if (student != null && student >= budget.perStudentDailyTokens()) {
                throw BudgetReachedException.forStudent();
            }
        }
    }

    /**
     * Records a call the student stopped: the provider reports usage only at the end of a stream, so the tokens are estimated and the
     * row says so (E3 plan §6). The budgets count it like any other.
     */
    public void recordEstimate(Long userId, LlmUse use, String model, int tokensIn, int tokensOut) {
        try {
            jdbc.update("INSERT INTO llm_usage (day, user_id, use, model, tokens_in, tokens_cached, tokens_out, estimated) "
                    + "VALUES (?, ?, ?, ?, ?, 0, ?, TRUE)", LocalDate.now(clock), userId, use.label(), model, tokensIn, tokensOut);
        } catch (RuntimeException e) {
            log.warn("A stopped call's usage could not be recorded: {}", e.getClass().getSimpleName());
        }
    }

    /** Records one finished call. A failure to record is logged and never fails the answer the student is waiting for. */
    public void record(Long userId, LlmUse use, String model, int tokensIn, int tokensCached, int tokensOut) {
        try {
            jdbc.update("INSERT INTO llm_usage (day, user_id, use, model, tokens_in, tokens_cached, tokens_out) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)", LocalDate.now(clock), userId, use.label(), model, tokensIn, tokensCached,
                    tokensOut);
        } catch (RuntimeException e) {
            log.warn("A model call's usage could not be recorded: {}", e.getClass().getSimpleName());
        }
    }
}
