package com.careerguidance.backend.memory;

import java.util.List;
import java.util.Optional;

/**
 * What the assistant remembers about a student across conversations (items M2 and M3; Decision 80), behind an interface so
 * the store can move (design record 3.6) without the assistant noticing.
 *
 * <p>Every method takes the student from the caller, and the caller takes it from the verified token: no method reads or
 * changes another student's notes (design record 3.9). With memory off, for the server or for the student, nothing is
 * written and nothing is read for a prompt.
 */
public interface MemoryStore {

    /** The longest a note's text may be, in characters. */
    int MAX_CONTENT = 200;

    /** The most notes a student may keep in their own words. */
    int MAX_STATED = 20;

    /** The most careers in focus remembered; older ones are forgotten first. The consent statement names this number (S1). */
    int MAX_CAREERS_LOOKED_AT = 5;

    /** The most suggestions waiting for the student at once (item M2). */
    int MAX_PENDING = 10;

    /** What a derived note is about, with the words its text starts with. */
    enum Topic {
        LOOKED_AT("focus", "Looked at "),
        CV_REVIEWED("cv", "Reviewed a CV for "),
        INTERVIEW_PRACTISED("interview", "Practised an interview for ");

        private final String key;
        private final String lead;

        Topic(String key, String lead) {
            this.key = key;
            this.lead = lead;
        }

        public String key() {
            return key;
        }

        public String lead() {
            return lead;
        }

        /** The stored topic of a note about this career, for example {@code focus:C014}. */
        public String of(String careerId) {
            return key + ":" + careerId;
        }

        /** The topic a stored key names, or empty for one this version does not know. */
        public static Optional<Topic> from(String stored) {
            if (stored == null) {
                return Optional.empty();
            }
            String key = stored.contains(":") ? stored.substring(0, stored.indexOf(':')) : stored;
            for (Topic topic : values()) {
                if (topic.key.equals(key)) {
                    return Optional.of(topic);
                }
            }
            return Optional.empty();
        }
    }

    /** The latest derived note about a career, with the career's title, for the fixed "Welcome back" greeting. */
    record CareerNote(Topic topic, String careerTitle) {
    }

    /** Whether memory is on for this student: the server's setting and their own switch. */
    boolean enabled(long userId);

    /** The student's own switch, whatever the server's setting. */
    boolean switchedOn(long userId);

    /** Switches memory on or off for the student; off deletes every note they have (Decision 80(a)). */
    void setEnabled(long userId, boolean on);

    /** Every note the student has, pending suggestions included, newest first. */
    List<Memory> list(long userId);

    /** The notes the assistant may use, newest first; empty when memory is off. */
    List<Memory> usable(long userId);

    /** The usable notes among {@code ids}, in the order of {@code ids}; a deleted one is simply absent. Empty when memory is off. */
    List<Memory> usableByIds(long userId, List<Long> ids);

    /** Remembers that something happened about a career; a repeat refreshes the same note. Nothing when memory is off. */
    void noteCareer(long userId, Topic topic, String careerId);

    /**
     * Keeps a note in the student's own words, after their click. Empty when memory is off, the words are empty once cleaned,
     * or the student already keeps {@link #MAX_STATED} such notes; an identical note is returned as it is.
     */
    Optional<Memory> remember(long userId, String words);

    /** Stores the model's suggestions as pending notes (item M2; Decision 80(d)); repeats of an existing note are skipped. */
    int suggest(long userId, List<String> notes);

    /** Keeps a pending suggestion; false if it is not the student's own pending note. */
    boolean keep(long userId, long memoryId);

    /** Deletes one note; false if it is not the student's own. */
    boolean delete(long userId, long memoryId);

    /** Deletes every note the student has; the number deleted. */
    int clear(long userId);

    /** The latest derived note about a career, for "Welcome back"; empty when memory is off or there is none. */
    Optional<CareerNote> latestCareerNote(long userId);

    /**
     * A student's words made safe to keep and to sit in a prompt: no brackets, braces, angle brackets, backticks or control
     * characters (so nothing can close a block or pose as a marker), one line, at most {@link #MAX_CONTENT} characters.
     */
    static String clean(String words) {
        if (words == null) {
            return "";
        }
        String text = words.replaceAll("[\\p{Cntrl}\\[\\]{}<>`]", " ").replaceAll("\\s+", " ").strip();
        return text.length() > MAX_CONTENT ? text.substring(0, MAX_CONTENT).strip() : text;
    }
}
