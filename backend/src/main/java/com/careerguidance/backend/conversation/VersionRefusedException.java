package com.careerguidance.backend.conversation;

/**
 * An edit, a regeneration or a switch the platform refuses before anything is generated or stored (E3; sprint-8b-specification.md,
 * FR-03's exceptions): a message that is not the student's to edit, an answer that answers no question of theirs, a version that is
 * not in the conversation, or a message that already has the most versions it can have. It says why, in one sentence (409).
 */
public class VersionRefusedException extends RuntimeException {

    public static final String NOT_EDITABLE = "Only a message you sent can be edited.";
    public static final String NOT_REGENERABLE = "Only an answer to a message you sent can be written again.";
    public static final String NOT_HERE = "That message is not in this conversation.";

    public VersionRefusedException(String message) {
        super(message);
    }

    /** The version limit (E3 plan §5.12), with its number. */
    public static VersionRefusedException tooMany(int max) {
        return new VersionRefusedException("This message already has " + max + " versions, the most it can have.");
    }
}
