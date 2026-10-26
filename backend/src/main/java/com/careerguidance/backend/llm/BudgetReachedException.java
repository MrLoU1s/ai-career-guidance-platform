package com.careerguidance.backend.llm;

/**
 * A daily token budget is used up (v2 plan 6.8): paid credits are a target for abuse, so one student cannot drain them and
 * the platform as a whole has a ceiling beneath the provider's own spend limit. Refused with a plain message before any
 * model call is made; nothing is lost, and the limit resets with the day.
 */
public class BudgetReachedException extends RuntimeException {

    public static final String STUDENT_MESSAGE =
            "You have reached today's limit for the assistant. It starts again tomorrow.";
    public static final String PLATFORM_MESSAGE =
            "The assistant has reached its limit for today. Please try again tomorrow.";

    private final boolean student;

    private BudgetReachedException(boolean student) {
        super(student ? STUDENT_MESSAGE : PLATFORM_MESSAGE);
        this.student = student;
    }

    public static BudgetReachedException forStudent() {
        return new BudgetReachedException(true);
    }

    public static BudgetReachedException forPlatform() {
        return new BudgetReachedException(false);
    }

    /** True when this student's own budget is used up, false when the platform's is. */
    public boolean isStudentBudget() {
        return student;
    }
}
