package com.careerguidance.backend.record;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.account.FieldRejectedException;
import com.careerguidance.backend.assistant.InputScreen;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The student's record (FR-13; v2 plan 6.18; Decision 100(g)): their education, work, projects, activities, skills and
 * certifications, one row per entry, each saved only by the student's own press. Every method takes the student from the caller,
 * which took it from the token; another student's entry is the same {@link NotFound} as one that never was (NFR-05). The record
 * has no field for a name, a contact detail or a referee (FR-13 rule 3). Nothing of an entry is logged.
 */
public class RecordEntries {

    public static final List<String> KINDS = List.of("education", "work", "project", "activity", "skill", "certification");
    public static final List<String> STATUSES = List.of("suggested", "started", "built");
    /** Where an entry may come from when the student saves it through the API; "coaching" only through "Add to my CV". */
    public static final Set<String> SAVED_FROM = Set.of("form", "conversation", "cv", "story");

    public static final int MAX_ENTRIES = 60;
    public static final int MAX_TITLE = 150;
    public static final int MAX_ORGANISATION = 150;
    public static final int MAX_DATE = 30;
    public static final int MAX_LINES = 8;
    public static final int MAX_LINE = 300;
    public static final int MAX_LINK = 300;
    public static final int MAX_REQUIREMENT = 300;

    private static final Pattern LINK = Pattern.compile("(?i)^https?://[^\\s]+$");

    /** One entry as the student sees it. */
    public record Entry(long id, String kind, String title, String organisation, String start, String end, List<String> lines,
            String link, String status, String source, String requirement, Instant createdAt, Instant updatedAt) {

        /** The entry in one line for a prompt: its kind, title, organisation, dates and lines; the caller puts it in a block. */
        public String asText() {
            StringBuilder text = new StringBuilder(title);
            if (organisation != null) {
                text.append(", ").append(organisation);
            }
            if (start != null || end != null) {
                text.append(" (").append(start == null ? "" : start).append(start != null && end != null ? " to " : "")
                        .append(end == null ? "" : end).append(')');
            }
            if (!lines.isEmpty()) {
                text.append(": ").append(String.join(" ", lines));
            }
            return text.toString();
        }
    }

    /** What the student types or confirms; {@code requirement} is set only by "Add to my CV". */
    public record Input(String kind, String title, String organisation, String start, String end, List<String> lines, String link,
            String status) {
    }

    public static class NotFound extends RuntimeException {

        public static final String MESSAGE = "That entry or CV was not found.";

        public NotFound() {
            super(MESSAGE);
        }
    }

    private static final TypeReference<List<String>> LINES = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    public RecordEntries(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    private static final String COLUMNS = "record_entry_id, kind, title, organisation, start_text, end_text, CAST(lines AS text) AS lines, "
            + "link, status, source, requirement, created_at, updated_at";

    /** The student's entries, by kind in the record's order, then oldest first. */
    public List<Entry> list(long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM record_entries WHERE user_id = ? ORDER BY array_position(ARRAY['education',"
                + "'work','project','activity','certification','skill']::varchar[], kind), created_at, record_entry_id",
                this::entry, userId);
    }

    public Entry get(long userId, long entryId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM record_entries WHERE record_entry_id = ? AND user_id = ?", this::entry,
                entryId, userId).stream().findFirst().orElseThrow(NotFound::new);
    }

    /** The student's projects, newest first. */
    public List<Entry> projects(long userId) {
        return list(userId).stream().filter(e -> "project".equals(e.kind())).sorted((a, b) -> b.createdAt().compareTo(a.createdAt()))
                .toList();
    }

    /**
     * Saves an entry the student pressed to save.
     *
     * @throws FieldRejectedException a field breaks its rule, or the record is full; nothing is saved
     */
    @Transactional
    public Entry create(long userId, Input input, String source, String requirement) {
        Input clean = validate(input);
        Integer count = jdbc.queryForObject("SELECT count(*) FROM record_entries WHERE user_id = ?", Integer.class, userId);
        if (count != null && count >= MAX_ENTRIES) {
            throw new FieldRejectedException("entries", "Your record holds " + MAX_ENTRIES + " entries, the most it can. Delete one "
                    + "to add another.");
        }
        Timestamp now = Timestamp.from(clock.instant());
        Long id = jdbc.queryForObject("INSERT INTO record_entries (user_id, kind, title, organisation, start_text, end_text, lines, "
                + "link, status, source, requirement, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?) "
                + "RETURNING record_entry_id", Long.class, userId, clean.kind(), clean.title(), clean.organisation(), clean.start(),
                clean.end(), json.writeValueAsString(clean.lines()), clean.link(), clean.status(), source,
                requirement == null ? null : cut(requirement, MAX_REQUIREMENT), now, now);
        return get(userId, id);
    }

    /** Changes an entry's fields; its kind may change too, and its source and requirement stay. */
    @Transactional
    public Entry update(long userId, long entryId, Input input) {
        get(userId, entryId);
        Input clean = validate(input);
        jdbc.update("UPDATE record_entries SET kind = ?, title = ?, organisation = ?, start_text = ?, end_text = ?, "
                + "lines = CAST(? AS jsonb), link = ?, status = ?, updated_at = ? WHERE record_entry_id = ? AND user_id = ?",
                clean.kind(), clean.title(), clean.organisation(), clean.start(), clean.end(), json.writeValueAsString(clean.lines()),
                clean.link(), clean.status(), Timestamp.from(clock.instant()), entryId, userId);
        return get(userId, entryId);
    }

    /** A project's status, moved only by the student's press, in any direction (FR-13 rule 8). */
    @Transactional
    public Entry setStatus(long userId, long entryId, String status) {
        Entry entry = get(userId, entryId);
        if (!"project".equals(entry.kind())) {
            throw new FieldRejectedException("status", "Only a project has a status.");
        }
        if (status == null || !STATUSES.contains(status)) {
            throw new FieldRejectedException("status", "Choose suggested, started or built.");
        }
        jdbc.update("UPDATE record_entries SET status = ?, updated_at = ? WHERE record_entry_id = ? AND user_id = ?", status,
                Timestamp.from(clock.instant()), entryId, userId);
        return get(userId, entryId);
    }

    /** Deletes an entry and takes it out of every version of the student's (FR-13 rule 20). */
    @Transactional
    public void delete(long userId, long entryId) {
        get(userId, entryId);
        jdbc.update("DELETE FROM record_entries WHERE record_entry_id = ? AND user_id = ?", entryId, userId);
        String id = String.valueOf(entryId);
        jdbc.update("UPDATE cv_versions SET entries = COALESCE((SELECT jsonb_agg(e) FROM jsonb_array_elements(entries) e "
                + "WHERE e::text <> ?), '[]'::jsonb), wording = wording - ? WHERE user_id = ?", id, id, userId);
    }

    /**
     * The record as the model reads it (FR-13 rules 15 and 18): one line an entry, neutralised as the student's other fields are, at
     * most {@code max}, projects and work first. The caller puts it inside its own block.
     */
    public List<String> forPrompt(long userId, int max) {
        List<String> lines = new ArrayList<>();
        for (Entry e : list(userId)) {
            String label = switch (e.kind()) {
                case "education" -> "Education";
                case "work" -> "Work";
                case "project" -> "Project (" + e.status() + ")";
                case "activity" -> "Activity";
                case "certification" -> "Certification";
                default -> "Skill";
            };
            lines.add(label + ": " + InputScreen.neutralise(cut(e.asText(), 400)));
            if (lines.size() >= max) {
                break;
            }
        }
        return lines;
    }

    /** Checks and tidies what the student typed; the first field that breaks a rule is named. */
    public static Input validate(Input input) {
        if (input == null) {
            throw new FieldRejectedException("kind", "Choose what kind of entry this is.");
        }
        String kind = input.kind() == null ? "" : input.kind().strip().toLowerCase(Locale.ROOT);
        if (!KINDS.contains(kind)) {
            throw new FieldRejectedException("kind", "Choose education, work, project, activity, skill or certification.");
        }
        String title = oneLine(input.title());
        if (title.isEmpty()) {
            throw new FieldRejectedException("title", "Give the entry a title.");
        }
        limit("title", title, MAX_TITLE);
        boolean skill = "skill".equals(kind);
        String organisation = skill ? null : blankToNull(oneLine(input.organisation()));
        limit("organisation", organisation, MAX_ORGANISATION);
        String start = skill ? null : blankToNull(oneLine(input.start()));
        String end = skill ? null : blankToNull(oneLine(input.end()));
        limit("start", start, MAX_DATE);
        limit("end", end, MAX_DATE);
        List<String> lines = new ArrayList<>();
        if (!skill && input.lines() != null) {
            for (int i = 0; i < input.lines().size(); i++) {
                String line = oneLine(input.lines().get(i));
                if (line.isEmpty()) {
                    continue;
                }
                limit("lines[" + i + "]", line, MAX_LINE);
                lines.add(line);
            }
        }
        if (lines.size() > MAX_LINES) {
            throw new FieldRejectedException("lines", "An entry holds at most " + MAX_LINES + " lines.");
        }
        String link = List.of("project", "activity", "certification").contains(kind) ? blankToNull(oneLine(input.link())) : null;
        if (link != null) {
            limit("link", link, MAX_LINK);
            if (!LINK.matcher(link).matches()) {
                throw new FieldRejectedException("link", "A link starts with http:// or https://.");
            }
        }
        String status = null;
        if ("project".equals(kind)) {
            status = input.status() == null ? "" : input.status().strip().toLowerCase(Locale.ROOT);
            if (!STATUSES.contains(status)) {
                throw new FieldRejectedException("status", "Choose suggested, started or built.");
            }
        }
        return new Input(kind, title, organisation, start, end, List.copyOf(lines), link, status);
    }

    private static void limit(String field, String value, int max) {
        if (value != null && value.length() > max) {
            throw new FieldRejectedException(field, "At most " + max + " characters.");
        }
    }

    /** One line: control characters and runs of spaces become one space, the ends trimmed. */
    static String oneLine(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
    }

    private static String blankToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    static String cut(String value, int max) {
        String s = oneLine(value);
        return s.length() <= max ? s : s.substring(0, max).strip();
    }

    private Entry entry(ResultSet rs, int row) throws SQLException {
        return new Entry(rs.getLong("record_entry_id"), rs.getString("kind"), rs.getString("title"), rs.getString("organisation"),
                rs.getString("start_text"), rs.getString("end_text"), json.readValue(rs.getString("lines"), LINES), rs.getString("link"),
                rs.getString("status"), rs.getString("source"), rs.getString("requirement"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    /** For a JSON body of the entry's own words, as the screens and the assistant's card send them. */
    public static Input inputOf(Map<String, Object> body) {
        Object lines = body.get("lines");
        List<String> list = new ArrayList<>();
        if (lines instanceof List<?> l) {
            l.forEach(v -> list.add(v == null ? "" : String.valueOf(v)));
        }
        return new Input(str(body.get("kind")), str(body.get("title")), str(body.get("organisation")), str(body.get("start")),
                str(body.get("end")), list, str(body.get("link")), str(body.get("status")));
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
