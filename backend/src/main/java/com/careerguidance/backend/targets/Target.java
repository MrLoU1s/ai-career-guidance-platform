package com.careerguidance.backend.targets;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What CV coaching, interview practice or a CV version is aimed at (Decision 149): a catalogue career, a direction profile written by
 * the model for a career outside the catalogue, or a job description the student keeps. It travels as one id with a prefix,
 * {@code career:C001}, {@code direction:12} or {@code job:5}; a bare id is read as {@code career:}, so every {@code careerId} parameter
 * that existed before keeps working unchanged.
 *
 * @param id the career's id, or the profile's or job description's number as text
 */
public record Target(Kind kind, String id) {

    /** The three kinds, each with the word that prefixes its id and is stored as the run's or session's kind. */
    public enum Kind {
        CAREER("career"), DIRECTION("direction"), JOB("job");

        private final String word;

        Kind(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    private static final Pattern CAREER_ID = Pattern.compile("[A-Za-z0-9]{1,10}");
    private static final Pattern NUMBER = Pattern.compile("[1-9][0-9]{0,17}");

    /** A value that names no target: an unknown prefix, or an id of the wrong shape. The flows refuse it in their own words. */
    public static class Invalid extends IllegalArgumentException {

        Invalid() {
            super("not a target");
        }
    }

    /**
     * Reads a prefixed id. Null for null or blank: nothing chosen.
     *
     * @throws Invalid the value names no target
     */
    public static Target parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        int colon = value.indexOf(':');
        String prefix = colon < 0 ? "career" : value.substring(0, colon).toLowerCase(Locale.ROOT);
        String id = colon < 0 ? value : value.substring(colon + 1).strip();
        return switch (prefix) {
            case "career" -> {
                if (!CAREER_ID.matcher(id).matches()) {
                    throw new Invalid();
                }
                yield new Target(Kind.CAREER, id.toUpperCase(Locale.ROOT));
            }
            case "direction" -> new Target(Kind.DIRECTION, number(id));
            case "job" -> new Target(Kind.JOB, number(id));
            default -> throw new Invalid();
        };
    }

    private static String number(String id) {
        if (!NUMBER.matcher(id).matches()) {
            throw new Invalid();
        }
        return id;
    }

    public static Target career(String careerId) {
        return new Target(Kind.CAREER, careerId);
    }

    public static Target direction(long profileId) {
        return new Target(Kind.DIRECTION, String.valueOf(profileId));
    }

    /** The profile's or the job description's number; only for those kinds. */
    public long number() {
        if (kind == Kind.CAREER) {
            throw new IllegalStateException("a career's id is not a number");
        }
        return Long.parseLong(id);
    }

    /** The prefixed id, as the screens send it back. */
    public String value() {
        return kind.word() + ":" + id;
    }

    @Override
    public String toString() {
        return value();
    }
}
