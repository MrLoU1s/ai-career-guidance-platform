package com.careerguidance.backend.memory;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * What the assistant knows about a student across conversations (v2 plan 6.9; Decision 93), behind an interface so the store can
 * move (design record 3.6) without the assistant noticing.
 *
 * <p>Every method takes the student from the caller, and the caller takes it from the verified token or from a row the student
 * owns: no method reads or changes another student's items (design record 3.9). With memory off, for the server or for the
 * student, nothing is written and nothing is read for a prompt or a greeting. A pending item is never read for either.
 */
public interface MemoryStore {

    /** The longest an item's text may be, in characters (the plan's 400). */
    int MAX_CONTENT = 400;

    /** The most items a student may keep in their own words. */
    int MAX_STATED = 40;

    /** The most items a student may have in all, pending and retired included. */
    int MAX_ITEMS = 120;

    /** The most careers in focus remembered; older ones are forgotten first. The consent statement names this number. */
    int MAX_CAREERS_LOOKED_AT = 5;

    /** The most suggestions waiting for the student at once. */
    int MAX_PENDING = 10;

    /** What an event is about, with the words its text starts with. */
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

        /** The stored topic of an event about this career, for example {@code focus:C014}. */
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

    /** The latest event about a career, with the career's title, for the fixed "Welcome back" greeting. */
    record CareerNote(Topic topic, String careerTitle) {
    }

    /**
     * One change the background job proposes (v2 plan 6.9): an item to add, or an update or retirement of a kept item it names.
     *
     * @param target the kept item an update or retirement changes; null for an addition
     */
    record Suggestion(Memory.Proposal proposal, Memory.Kind kind, String content, Long target) {
    }

    /** The model-written "Welcome back" and the questions offered with it (v2 plan 6.9). */
    record Welcome(String greeting, List<String> followUps) {
    }

    /** A conversation's summary (v2 plan 6.9), with the day the conversation started. */
    record Recap(long conversationId, String content, java.time.Instant startedAt) {
    }

    /** Whether memory is on for this student: the server's setting and their own switch. */
    boolean enabled(long userId);

    /** The student's own switch, whatever the server's setting. */
    boolean switchedOn(long userId);

    /** Switches memory on or off for the student; off deletes every item, summary of a conversation and greeting they have. */
    void setEnabled(long userId, boolean on);

    /** Every item the student has, pending and retired included, newest first. */
    List<Memory> list(long userId);

    /** One of the student's own items, in any status. */
    Optional<Memory> find(long userId, long itemId);

    /** The items the assistant may use (kept), newest first; empty when memory is off. */
    List<Memory> usable(long userId);

    /** The usable items among {@code ids}, in the order of {@code ids}; a deleted one is simply absent. Empty when memory is off. */
    List<Memory> usableByIds(long userId, List<Long> ids);

    /**
     * The usable items closest in meaning to {@code vector}, nearest first, leaving out {@code excluded}; items with no embedding
     * yet are not found. Empty when memory is off.
     */
    List<Memory> nearest(long userId, float[] vector, int limit, Collection<Long> excluded);

    /** Remembers that something happened about a career; a repeat refreshes the same item. Nothing when memory is off. */
    void noteCareer(long userId, Topic topic, String careerId, String evidence);

    /**
     * As {@link #noteCareer}, with the platform's own words for what happened (v2 plan 6.11, I6: a finished practice interview's
     * progress, "Practised an interview for Nurse: ..."). The same item as the career's event, so a later session refreshes it. The
     * words are cleaned and cut to {@link #MAX_CONTENT}. Nothing when memory is off.
     */
    void noteProgress(long userId, Topic topic, String careerId, String content, String evidence);

    /**
     * Keeps an item in the student's own words, after their click. Empty when memory is off, the words are empty once cleaned, or
     * the student already keeps {@link #MAX_STATED} such items; an identical item is returned as it is.
     */
    Optional<Memory> remember(long userId, Memory.Kind kind, String words);

    /**
     * Stores the background job's proposals as pending items (Decision 80(d)): a repeat of an item the student has, an update or
     * retirement of anything but their own kept item, and anything past {@link #MAX_PENDING} waiting are skipped.
     *
     * @return how many were stored
     */
    int suggest(long userId, List<Suggestion> suggestions, String evidence);

    /** An interest facet the student kept on their own press; {@code edited} when they changed the model's words first. */
    record KeptInterest(String content, boolean edited) {
    }

    /** The evidence of an item kept from the say-back at the end of the interest check (Decision 95(c)). */
    String INTEREST_CHECK = "interest-check";

    /** The evidence of an interest item kept from a card in a guided exploration (Decision 95(f)). */
    String INTEREST_FACET = "interest-facet";

    /**
     * Keeps the interest facets a student kept on their own press (Decision 95(c)) as kept items of kind interest: the press is the
     * keep, so they are not pending. An edited facet counts as the student's own words. With {@code replacing}, the student's kept
     * interest items of the same evidence that are not among these become no longer current, so a check taken again does not leave
     * the old facets in use. A repeat of a kept item and anything past {@link #MAX_ITEMS} are skipped. Nothing when memory is off.
     *
     * @return how many were kept
     */
    int keepInterests(long userId, List<KeptInterest> facets, String evidence, boolean replacing);

    /**
     * What a student said about a recommended career on its card (Decision 94 option 5): kept as a decision item about that career,
     * on the student's click, which is the keep. The platform writes it, as it writes an event (only an event may carry a topic): the
     * topic names the mark and the career ({@code notfor:C001}) and the text is the platform's ("Not for me: Software Engineer"). The
     * student sees it in the memory panel and may delete it there or clear it on the card. The ranking reads it as a rule, never as
     * text.
     */
    enum CareerMark {
        INTERESTED("interested", "Interested in "),
        NOT_FOR_ME("notfor", "Not for me: ");

        private final String key;
        private final String lead;

        CareerMark(String key, String lead) {
            this.key = key;
            this.lead = lead;
        }

        public String key() {
            return key;
        }

        public String lead() {
            return lead;
        }

        /** The stored topic of this mark on a career, for example {@code notfor:C001}. */
        public String of(String careerId) {
            return key + ":" + careerId;
        }

        /** The stored topic of this mark on a direction beyond the catalogue (Decision 150), for example {@code notfor:d-3fa9c01b2e}. */
        public String ofDirection(String title) {
            return key + ":d-" + DirectionTitle.digest(title);
        }

        /** Whether a mark's topic is on a direction and not on a catalogue career (no career's id starts "d-"). */
        public static boolean onDirection(String topic) {
            return topic != null && topic.contains(":d-");
        }

        /** The mark a stored topic names, or empty for any other topic. */
        public static Optional<CareerMark> from(String topic) {
            if (topic == null || !topic.contains(":")) {
                return Optional.empty();
            }
            String key = topic.substring(0, topic.indexOf(':'));
            for (CareerMark mark : values()) {
                if (mark.key.equals(key)) {
                    return Optional.of(mark);
                }
            }
            return Optional.empty();
        }

        /** The career a mark's topic names. */
        public static String careerOf(String topic) {
            return topic.substring(topic.indexOf(':') + 1);
        }
    }

    /**
     * Marks an active career "Interested" or "Not for me", replacing any mark the student had on it, or clears the mark when
     * {@code mark} is null. False when memory is off, the career is not active, or the student holds {@link #MAX_ITEMS} items.
     */
    boolean markCareer(long userId, String careerId, CareerMark mark);

    /** One mark the student set on a direction beyond the catalogue, by the title it was marked under. */
    record DirectionMark(String title, CareerMark mark) {
    }

    /**
     * Marks a direction beyond the catalogue "Interested" or "Not for me" by its title (Decision 150), replacing any mark the student
     * had on it, or clears the mark when {@code mark} is null. A direction is a title the model wrote, not a record, so there is nothing
     * to look up: the caller checks that the title is one of the student's directions. False when memory is off, the title is empty,
     * or the student holds {@link #MAX_ITEMS} items.
     */
    boolean markDirection(long userId, String title, CareerMark mark);

    /** The marks the student set on directions, newest first; none when memory is off. */
    default List<DirectionMark> directionMarks(long userId) {
        List<DirectionMark> found = new java.util.ArrayList<>();
        for (Memory item : usable(userId)) {
            var mark = CareerMark.from(item.topic());
            if (mark.isPresent() && CareerMark.onDirection(item.topic()) && item.kind() == Memory.Kind.DECISION
                    && item.content().startsWith(mark.get().lead())) {
                String title = item.content().substring(mark.get().lead().length()).strip();
                if (!title.isEmpty()) {
                    found.add(new DirectionMark(title, mark.get()));
                }
            }
        }
        return List.copyOf(found);
    }

    /** Keeps a pending item, applying its proposal; false if it is not the student's own pending item. */
    boolean keep(long userId, long itemId);

    /** The student marks one of their own kept items no longer current (the memory screen's "No longer current"); false if it is not their own kept item. */
    boolean markNoLongerCurrent(long userId, long itemId);

    /**
     * Changes the text of one of the student's own pending or kept items; a kept item becomes their own words. False if it is not
     * theirs, is retired, or the words are empty once cleaned.
     */
    boolean edit(long userId, long itemId, String words);

    /** Deletes one item; false if it is not the student's own. */
    boolean delete(long userId, long itemId);

    /** Deletes every item, conversation summary and greeting the student has; the number of items deleted. */
    int clear(long userId);

    /** The latest event about a career, for the fixed "Welcome back"; empty when memory is off or there is none. */
    Optional<CareerNote> latestCareerNote(long userId);

    /** The model-written greeting, if one is current; empty when memory is off. */
    Optional<Welcome> welcome(long userId);

    /** Stores the student's greeting, replacing any before; nothing when memory is off. */
    void writeWelcome(long userId, long conversationId, Welcome welcome);

    /** The summary of the student's latest summarised conversation other than {@code excluded}; empty when memory is off. */
    Optional<Recap> latestRecap(long userId, long excluded);

    /** The summary of one of the student's own conversations; empty when memory is off or it has none. */
    Optional<Recap> recap(long userId, long conversationId);

    /**
     * Records that the background job has read one of the student's own conversations up to message {@code through}, with the
     * conversation's summary when it wrote one (null leaves the summary as it was). Nothing when memory is off.
     */
    void saveDigest(long userId, long conversationId, String recap, long through);

    /**
     * A student's or a model's words made safe to keep and to sit in a prompt: no brackets, braces, angle brackets, backticks or
     * control characters (so nothing can close a block or pose as a marker), one line, at most {@link #MAX_CONTENT} characters.
     */
    static String clean(String words) {
        return clean(words, MAX_CONTENT);
    }

    /** As {@link #clean(String)}, cut at {@code max} characters. */
    static String clean(String words, int max) {
        if (words == null) {
            return "";
        }
        String text = words.replaceAll("[\\p{Cntrl}\\[\\]{}<>`]", " ").replaceAll("\\s+", " ").strip();
        return text.length() > max ? text.substring(0, max).strip() : text;
    }
}
