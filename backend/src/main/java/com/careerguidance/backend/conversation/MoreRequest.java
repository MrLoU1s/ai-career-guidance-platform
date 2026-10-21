package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Map;

/**
 * "Tell me more" (item X2; Decision 66(g)). The student's message is stored as {@link #QUESTION}, marked by the button
 * ({@code meta.more}) and never by an intent vote; the model is sent {@link #REQUEST} in place of passages and a question,
 * and the passages already in the conversation are what it answers from. The same text is used when the turn is carried
 * into a later prompt, so the prompt still extends the last.
 */
public final class MoreRequest {

    public static final String QUESTION = "Tell me more";

    /** The key in {@code messages.meta} that marks a "Tell me more" message, on both the student's and the answer. */
    public static final String MARK = "more";

    /** The key in {@code messages.meta} that holds the markers an answer kept (item T1); absent when none are recorded. */
    public static final String CITATIONS = "citations";

    /** Decision 66(g), word for word. */
    static final String REQUEST = "Student's request: Tell me more.\n"
            + "(Answer the previous question more fully, in about 200 words, using the numbered passages already given in "
            + "this conversation. Add what your last answer left out instead of repeating it. Every rule above still applies.)";

    private MoreRequest() {
    }

    public static Map<String, Object> mark() {
        return Map.of(MARK, true);
    }

    public static boolean isMoreMessage(Message message) {
        return message != null && message.getMeta() != null && Boolean.TRUE.equals(message.getMeta().get(MARK));
    }

    /**
     * Whether "Tell me more" may follow the conversation as it stands (Decision 67): its latest message is an answer that
     * was built from passages, kept at least one checked marker, and was not itself a "Tell me more" answer.
     */
    public static boolean canFollow(List<Message> history) {
        return !history.isEmpty() && canFollow(history.getLast());
    }

    static boolean canFollow(Message latest) {
        return PassageNumbers.showedPassages(latest) && cites(latest.getMeta());
    }

    /** The same rule for an answer that has just been made and is not stored yet. */
    public static boolean canFollow(Grounding grounding, Map<String, Object> meta) {
        return grounding != null && !grounding.retrieved().isEmpty() && !Boolean.TRUE.equals(meta.get(MARK))
                && cites(meta);
    }

    /**
     * An answer that records its markers must have kept one, so a decline, which uses no passage, gets no button. An answer
     * that records none at all (citations off, or stored before T1) has nothing to test and falls back to Decision 66(g).
     */
    private static boolean cites(Map<String, Object> meta) {
        return meta == null || !(meta.get(CITATIONS) instanceof List<?> kept) || !kept.isEmpty();
    }
}
