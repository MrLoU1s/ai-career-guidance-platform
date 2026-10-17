package com.careerguidance.backend.conversation;

import java.util.List;

/**
 * The numbers the passages carry across a conversation (Decision 66(a)). Each answer that shows new passages stores the
 * number of its first passage in {@code meta}, and a passage of rank r is shown as {@code first + r - 1}. A new turn starts
 * at the highest number shown so far in the conversation, plus one, and an earlier turn keeps its numbers whatever the
 * window drops, so every prompt still extends the last. A message stored before this has no stored number and is rendered
 * from [1], as it was shown then.
 */
public final class PassageNumbers {

    /** The key in {@code messages.meta} that holds an answer's first passage number. */
    public static final String FIRST = "first_passage";

    private PassageNumbers() {
    }

    /** The number an answer's first passage was shown with: the stored one, or 1 for an answer stored before numbering. */
    static int first(Message answer) {
        return answer != null && answer.getMeta() != null && answer.getMeta().get(FIRST) instanceof Number stored
                ? stored.intValue() : 1;
    }

    static int numberOf(int first, int rank) {
        return first + rank - 1;
    }

    /** Whether the answer showed the model passages of its own: a "Tell me more" answer, and a fixed reply, did not. */
    static boolean showedPassages(Message answer) {
        return answer != null && answer.getSender() == Message.Sender.ASSISTANT && !MoreRequest.isMoreMessage(answer)
                && answer.getGrounding() != null && !answer.getGrounding().retrieved().isEmpty();
    }

    /** The highest number shown anywhere in the conversation so far, or 0. */
    static int highest(List<Message> history) {
        int highest = 0;
        for (Message message : history) {
            if (showedPassages(message)) {
                int first = first(message);
                for (Grounding.Passage passage : message.getGrounding().retrieved()) {
                    highest = Math.max(highest, numberOf(first, passage.rank()));
                }
            }
        }
        return highest;
    }

    /** The number the next turn's first passage takes. */
    public static int next(List<Message> history) {
        return highest(history) + 1;
    }
}
