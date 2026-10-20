package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Locale;

/**
 * The kinds of question a practice interview asks and the method each is judged by (item C of the W3 plan; Decision 74). A kind of
 * question has one default method; an example question may also be looked at with its alternative (STAR or CAR). Every method is
 * one a knowledge-base document teaches from two university careers-service sources (Decision 68): STAR, Present Past Future, CAR,
 * and strength, evidence, value. A method that cannot be sourced twice is not here.
 *
 * <p>The sentences below are fixed interface text and prompt wording written by the AI on Muiyuro's instruction (Decision 74; Hard
 * Rule 6 reserves prompt wording for a stronger model, and the owner has overridden that for this item). They are held in one place
 * so that a turn renders the same way when it is new and when it is carried into a later prompt (Decision 65).
 */
public final class InterviewMethods {

    /** What a question asks for. The names are the setting's: {@code app.assistant.interview.plan}. */
    public enum Type {
        /** "Tell me about yourself and why this career": judged by Present, Past, Future. */
        INTRODUCTION("an introduction"),
        /** "Tell me about a time": judged by STAR, or by CAR if the student asks for the other approach. */
        EXAMPLE("an example"),
        /** "What strengths would you bring": judged by strength, evidence, value. */
        STRENGTHS("a strengths");

        private final String article;

        Type(String article) {
            this.article = article;
        }

        /** "an example question", as the turn message says it. */
        String label() {
            return article + " question";
        }

        public static Type of(String name, Type otherwise) {
            if (name == null) {
                return otherwise;
            }
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return otherwise;
            }
        }
    }

    /** How an answer is judged. The setting names each method's passages by {@link #key()}. */
    public enum Method {
        PRESENT_PAST_FUTURE("the Present, Past, Future method: say whether the answer covered what the student is doing now, the "
                + "earlier experience that prepares them for this career, and what they hope to do next, and whether it stayed "
                + "short and relevant to the career"),
        STAR("the STAR method: say which of the situation, task, action and result the answer gave and which it left out"),
        CAR("the CAR method: say which of the context, action and result the answer gave and which it left out, and whether the "
                + "action was what the student did themselves"),
        STRENGTH_EVIDENCE_VALUE("the strength, evidence, value method: say whether the answer named strengths that fit this career, "
                + "gave a real example or account for each, and said how each would be valuable in this work");

        private final String judgedBy;

        Method(String judgedBy) {
            this.judgedBy = judgedBy;
        }

        /** The sentence part after "Judge it by". */
        String judgedBy() {
            return judgedBy;
        }

        /** How the method is named to the student. */
        public String label() {
            return switch (this) {
                case STAR -> "STAR";
                case CAR -> "CAR";
                case PRESENT_PAST_FUTURE -> "Present, Past, Future";
                case STRENGTH_EVIDENCE_VALUE -> "strength, evidence, value";
            };
        }

        /** The name in the setting: {@code present-past-future}, {@code star}, {@code car}, {@code strength-evidence-value}. */
        public String key() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }

        /** The method an example question is looked at with when the student asks for a different approach; null if there is none. */
        public Method alternative() {
            return switch (this) {
                case STAR -> CAR;
                case CAR -> STAR;
                default -> null;
            };
        }

        /** The parts of the method in words, for the sentence that tells the student the approach has changed. */
        public String parts() {
            return switch (this) {
                case STAR -> "situation, task, action, result";
                case CAR -> "context, action, result";
                case PRESENT_PAST_FUTURE -> "present, past, future";
                case STRENGTH_EVIDENCE_VALUE -> "strength, evidence, value";
            };
        }

        public static Method of(String name, Method otherwise) {
            if (name == null) {
                return otherwise;
            }
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return otherwise;
            }
        }
    }

    /** Where the student's examples will come from, chosen at the start of a session. */
    public enum ExampleKind {
        STUDY("from the student's studies or projects "),
        VOLUNTEERING("from the student's volunteering "),
        WORK("from the student's paid or work experience ");

        private final String fromPhrase;

        ExampleKind(String fromPhrase) {
            this.fromPhrase = fromPhrase;
        }

        public String fromPhrase() {
            return fromPhrase;
        }

        /** The kind named by the start request, or null for none or anything this version does not have. */
        public static ExampleKind of(String name) {
            if (name == null) {
                return null;
            }
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private InterviewMethods() {
    }

    /** The method a kind of question is judged by unless the student asks for another approach. */
    public static Method defaultMethod(Type type) {
        return switch (type) {
            case INTRODUCTION -> Method.PRESENT_PAST_FUTURE;
            case EXAMPLE -> Method.STAR;
            case STRENGTHS -> Method.STRENGTH_EVIDENCE_VALUE;
        };
    }

    /**
     * What the model is told to ask for as the next question of a kind. An example question names one skill of the career, a
     * different one each time, chosen by the platform: the real stack showed that a model told to vary the example asked the same
     * question word for word (2026-10-20). Without a skill (a session begun before skills were kept) the older instruction is used.
     */
    static String ask(Type type, ExampleKind kind, String skill) {
        return switch (type) {
            case INTRODUCTION -> "ask the student to tell you about themselves and why this career interests them";
            case EXAMPLE -> {
                String from = kind == null ? "from the student's own studies, work, volunteering or life " : kind.fromPhrase();
                yield skill == null
                        ? "ask for a real example " + from + "that would show what the passages say this work involves or the "
                                + "skills it draws on, a different one each time"
                        : "ask for a real example " + from + "of a time they used " + skill + ", one of the skills this career "
                                + "draws on";
            }
            case STRENGTHS -> "ask which strengths the student would bring to this career and how they have shown them";
        };
    }

    /**
     * The type of the {@code k}th question of a plan, counting from 1; the plan repeats when a session is longer than it.
     *
     * @param plan the setting's kinds in order, never empty
     */
    public static Type typeAt(List<Type> plan, int k) {
        return plan.get(Math.floorMod(k - 1, plan.size()));
    }
}
