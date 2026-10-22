package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * How a practice-interview turn is shown to the model (item G3; Decision 69(c)), in one place so that a turn is rendered the same
 * way when it is new and when it is carried into a later prompt (Decision 65). The rendering depends only on the stored
 * messages: the question an answer responds to is the one stored with the assistant message before it, and the number of the
 * question is the number of the student's messages, up to and including this one, that the interview answered (a follow-up counts
 * as a question). A message answered by something else, such as the fixed reply to a student in distress, is not an answer and
 * does not use up a question.
 */
public final class InterviewPrompt {

    /** The flow's name, as the interview's replies record it in {@code messages.meta.flow}. */
    public static final String FLOW = "interview";

    /** The key in {@code messages.meta} of an assistant message that holds the question it asked; the opening has one too. */
    public static final String QUESTION = "question";

    /** The key in {@code messages.meta} that marks the reply to ending the session: it answers nothing, so it uses no question. */
    public static final String STOPPED = "stopped";

    /** The keys in {@code messages.meta} of an assistant message that asked a question: its kind and the method it is judged by. */
    public static final String TYPE = "question_type";
    public static final String METHOD = "method";

    /** On the opening message: where the student chose their examples to come from, when they chose (Decision 74). */
    public static final String EXAMPLE_KIND = "example_kind";

    /** On the opening message: the career's skills the example questions are about, in the order they are asked (Decision 74). */
    public static final String SKILLS = "skills";

    /** Marks the reply that put the same question again for another approach: it answers nothing, so it uses no question. */
    public static final String REFRAMED = "reframed";

    /**
     * On the student's message that asked for a stronger version of their answer, and on the reply to it (Decision 83(e)): neither
     * answers a question, so neither uses one up. {@code rewrite_request} on the student's message holds the request the model was sent,
     * which a later prompt shows again exactly as it was (Decision 65).
     */
    public static final String REWRITE = "rewrite";
    public static final String REWRITE_REQUEST = "rewrite_request";

    /** Words that skip a question, with a trailing full stop or space ignored; the same as the other flows' skip words. */
    public static final Set<String> SKIP_WORDS = Set.of("skip", "pass", "skip this question", "next");

    /** Decision 69(c): what the model is shown in place of an answer the student skipped. */
    static final String SKIPPED = "(The student skipped this question.)";

    private InterviewPrompt() {
    }

    /** Whether a message of the student's skips the question it answers. */
    public static boolean isSkip(String said) {
        return said != null && SKIP_WORDS.contains(said.strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", ""));
    }

    /**
     * One answer with the question it answers (Decision 69(c), extended by Decision 74). {@code k} is that question's number and
     * {@code n} the planned number. The third line names the kind of question and the method to judge it by, and says what kind of
     * question to ask next; on the last question it tells the model the interview is over.
     *
     * @param plan the setting's kinds of question, in order; the next question's kind is the plan's {@code k + 1}th
     * @param kind where the student chose their examples to come from, or null
     */
    public static String turn(List<Message> history, int index, String answer, int k, int n, List<InterviewMethods.Type> plan) {
        Message asked = askedBefore(history, index);
        InterviewMethods.Type type = typeOf(asked);
        InterviewMethods.Method method = methodOf(asked, type);
        String question = asked == null ? null : (String) asked.getMeta().get(QUESTION);
        String closing;
        if (k >= n) {
            closing = "(This answers question " + n + " of " + n + ", the last, " + type.label() + ": the interview is over. Judge it "
                    + "by " + method.judgedBy() + ". Give your guidance only, and do not ask another question.)";
        } else {
            InterviewMethods.Type next = InterviewMethods.typeAt(plan, k + 1);
            closing = "(This answers question " + k + " of " + n + ", " + type.label() + ". Judge it by " + method.judgedBy()
                    + ". Give your guidance, then the next question: "
                    + InterviewMethods.ask(next, exampleKind(history), skillForQuestion(history, plan, k + 1)) + ".)";
        }
        return "Interview question: " + (question == null ? "" : question) + "\nStudent's answer: "
                + (isSkip(answer) ? SKIPPED : answer) + "\n" + closing;
    }

    /**
     * The assistant message that asked the question the student's message at {@code index} answers (pass the history's size for a
     * message not yet stored): the nearest one before it that stored a question, or null if none did. The nearest, because a reply
     * that asked nothing, such as the fixed reply to a student in distress, leaves the question to answer where it was.
     */
    public static Message askedBefore(List<Message> history, int index) {
        for (int i = Math.min(index, history.size()) - 1; i >= 0; i--) {
            Message before = history.get(i);
            if (before.getSender() == Message.Sender.ASSISTANT && before.getMeta() != null
                    && before.getMeta().get(QUESTION) instanceof String) {
                return before;
            }
        }
        return null;
    }

    /** The question the student's message at {@code index} answers, or null. */
    public static String questionBefore(List<Message> history, int index) {
        Message asked = askedBefore(history, index);
        return asked == null ? null : (String) asked.getMeta().get(QUESTION);
    }

    /** The kind of a stored question; a session begun before kinds existed asked examples. */
    public static InterviewMethods.Type typeOf(Message asked) {
        return asked == null || asked.getMeta() == null ? InterviewMethods.Type.EXAMPLE
                : InterviewMethods.Type.of((String) asked.getMeta().get(TYPE), InterviewMethods.Type.EXAMPLE);
    }

    /** The method a stored question is judged by; a session begun before methods existed used STAR. */
    public static InterviewMethods.Method methodOf(Message asked, InterviewMethods.Type type) {
        return asked == null || asked.getMeta() == null ? InterviewMethods.defaultMethod(type)
                : InterviewMethods.Method.of((String) asked.getMeta().get(METHOD), InterviewMethods.defaultMethod(type));
    }

    /**
     * The skill the {@code q}th question is about when it asks for an example: the career's skills in turn, one for each example
     * question of the plan, so no two example questions ask for the same thing. Null for any other kind of question, and for a
     * session begun before skills were kept.
     */
    public static String skillForQuestion(List<Message> history, List<InterviewMethods.Type> plan, int q) {
        if (InterviewMethods.typeAt(plan, q) != InterviewMethods.Type.EXAMPLE) {
            return null;
        }
        List<String> skills = skills(history);
        if (skills.isEmpty()) {
            return null;
        }
        int examples = 0;
        for (int i = 1; i <= q; i++) {
            if (InterviewMethods.typeAt(plan, i) == InterviewMethods.Type.EXAMPLE) {
                examples++;
            }
        }
        return skills.get((examples - 1) % skills.size());
    }

    /** The skills kept on the opening message, or none. */
    public static List<String> skills(List<Message> history) {
        for (Message message : history) {
            if (message.getSender() == Message.Sender.ASSISTANT && message.getMeta() != null
                    && message.getMeta().get(SKILLS) instanceof List<?> list) {
                return list.stream().filter(String.class::isInstance).map(String.class::cast).toList();
            }
        }
        return List.of();
    }

    /** Where the student chose their examples to come from at the start of the session, or null: it is on the opening message. */
    public static InterviewMethods.ExampleKind exampleKind(List<Message> history) {
        for (Message message : history) {
            if (message.getSender() == Message.Sender.ASSISTANT && message.getMeta() != null
                    && message.getMeta().get(EXAMPLE_KIND) instanceof String kind) {
                return InterviewMethods.ExampleKind.of(kind);
            }
        }
        return null;
    }

    /**
     * The number of the question the student's message at {@code index} answers: the student's messages up to it that the
     * interview answered, and the message itself. For a message not stored yet, pass the index of the history's last message and
     * add one.
     */
    public static int ordinal(List<Message> history, int index) {
        int count = 0;
        for (int i = 0; i <= index && i < history.size(); i++) {
            if (history.get(i).getSender() == Message.Sender.STUDENT
                    && (i == index || (i + 1 < history.size() && answeredByInterview(history.get(i + 1))))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Whether an assistant message answered a student's message as an answer in the interview: it was written by the interview
     * flow, as against a fixed reply the engine chose, and it was neither the reply to ending the session, nor the same question put
     * again for another approach, nor a stronger version of an answer already given.
     */
    public static boolean answeredByInterview(Message reply) {
        return reply.getSender() == Message.Sender.ASSISTANT && reply.getMeta() != null
                && FLOW.equals(reply.getMeta().get("flow")) && !Boolean.TRUE.equals(reply.getMeta().get(STOPPED))
                && !Boolean.TRUE.equals(reply.getMeta().get(REFRAMED)) && !Boolean.TRUE.equals(reply.getMeta().get(REWRITE));
    }

    /** Whether a message is the student's press of "Show me a stronger version" (Decision 83(e)). */
    public static boolean isRewriteRequest(Message message) {
        return message != null && message.getSender() == Message.Sender.STUDENT && message.getMeta() != null
                && Boolean.TRUE.equals(message.getMeta().get(REWRITE));
    }

    /** Whether a message is the reply to that press. */
    public static boolean isRewriteReply(Message message) {
        return message != null && message.getSender() == Message.Sender.ASSISTANT && message.getMeta() != null
                && Boolean.TRUE.equals(message.getMeta().get(REWRITE));
    }

    /** The request the model was sent for a rewrite, as it was sent; the message's own words if none was kept. */
    public static String rewriteRequestOf(Message request) {
        return request.getMeta() != null && request.getMeta().get(REWRITE_REQUEST) instanceof String text ? text : request.getContent();
    }
}
