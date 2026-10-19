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
     * One answer with the question it answers, Decision 69(c) word for word. {@code k} is that question's number and {@code n}
     * the planned number; the last question's third line tells the model the interview is over.
     */
    public static String turn(String question, String answer, int k, int n) {
        String closing = k >= n
                ? "(This answers question " + n + " of " + n + ", the last: the interview is over. Give your guidance only, "
                        + "and do not ask another question.)"
                : "(This answers question " + k + " of " + n + ". Give your guidance, then the next question.)";
        return "Interview question: " + (question == null ? "" : question) + "\nStudent's answer: "
                + (isSkip(answer) ? SKIPPED : answer) + "\n" + closing;
    }

    /**
     * The question the student's message at {@code index} answers (pass the history's size for a message not yet stored): the one
     * stored with the nearest assistant message before it that asked one, or null if none did. The nearest, because a reply that
     * asked nothing, such as the fixed reply to a student in distress, leaves the question to answer where it was.
     */
    public static String questionBefore(List<Message> history, int index) {
        for (int i = Math.min(index, history.size()) - 1; i >= 0; i--) {
            Message before = history.get(i);
            if (before.getSender() == Message.Sender.ASSISTANT && before.getMeta() != null
                    && before.getMeta().get(QUESTION) instanceof String question) {
                return question;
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
     * flow, as against a fixed reply the engine chose, and it was not the reply to ending the session.
     */
    public static boolean answeredByInterview(Message reply) {
        return reply.getSender() == Message.Sender.ASSISTANT && reply.getMeta() != null
                && FLOW.equals(reply.getMeta().get("flow")) && !Boolean.TRUE.equals(reply.getMeta().get(STOPPED));
    }
}
