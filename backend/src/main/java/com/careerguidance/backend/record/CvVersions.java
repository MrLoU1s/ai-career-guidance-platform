package com.careerguidance.backend.record;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.account.FieldRejectedException;
import com.careerguidance.backend.record.RecordEntries.Entry;
import com.careerguidance.backend.record.RecordEntries.NotFound;
import com.careerguidance.backend.recommendation.DirectionActs;
import com.careerguidance.backend.targets.Target;
import com.careerguidance.backend.targets.Targets;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The student's CV versions (FR-13; v2 plan 6.18): usually one per job, each choosing and ordering entries of the record, with a
 * profile statement the student typed and any lines this version words differently (a rewrite the student pressed to use). The file
 * is made from a version on each download and never kept. Everything is the caller's own; another student's version is
 * {@link NotFound}.
 */
public class CvVersions {

    public static final int MAX_VERSIONS = 20;
    public static final int MAX_NAME = 80;
    public static final int MAX_PROFILE = 600;

    /**
     * A version as the student sees it.
     *
     * @param target the career or direction it is aimed at beside its job description (Decision 149): {@code career:C001} or
     *        {@code direction:12}; null when none
     * @param targetKind {@code career} or {@code direction}: a direction's data was written by the model, and the builder says so
     * @param targetTitle the target's title; null when none, or when a direction's profile was cleared
     */
    public record Version(long id, String name, Long jobDescriptionId, String jobTitle, String profile, List<Long> entries,
            Map<String, List<String>> wording, Instant createdAt, Instant updatedAt, String target, String targetKind,
            String targetTitle) {

        public Version(long id, String name, Long jobDescriptionId, String jobTitle, String profile, List<Long> entries,
                Map<String, List<String>> wording, Instant createdAt, Instant updatedAt) {
            this(id, name, jobDescriptionId, jobTitle, profile, entries, wording, createdAt, updatedAt, null, null, null);
        }
    }

    /**
     * What the student sets on a version.
     *
     * @param target a career or a direction to aim the version at ({@code career:C001}, a bare career id, or {@code direction:12});
     *        null keeps what the version has, an empty value clears it (so a caller written before targets changes nothing)
     */
    public record Spec(String name, Long jobDescriptionId, String profile, List<Long> entries, Map<String, List<String>> wording,
            String target) {

        public Spec(String name, Long jobDescriptionId, String profile, List<Long> entries, Map<String, List<String>> wording) {
            this(name, jobDescriptionId, profile, entries, wording, null);
        }
    }

    /** A version with its entries resolved, in order, each with this version's lines: what the layout reads. */
    public record Document(Version version, List<Entry> entries) {
    }

    private static final TypeReference<List<Long>> IDS = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, List<String>>> WORDING = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final RecordEntries record;
    private final Clock clock;
    /** Resolves and names targets (Decision 149); set by the wiring; null leaves a version with no target. */
    private Targets targets;

    public CvVersions(JdbcTemplate jdbc, JsonMapper json, RecordEntries record, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.record = record;
        this.clock = clock;
    }

    public void setTargets(Targets targets) {
        this.targets = targets;
    }

    /** Counts a version aimed at a direction in the gap log (Decision 150); null counts nothing. */
    private DirectionActs acts;

    public void setActs(DirectionActs acts) {
        this.acts = acts;
    }

    /** One act on a direction when a version is aimed at one (Decision 150): the growth list's count, never the student. */
    private void noteDirection(String target) {
        if (acts == null || targets == null || target == null || !target.startsWith(Target.Kind.DIRECTION.word() + ":")) {
            return;
        }
        try {
            targets.title(Target.parse(target)).ifPresent(acts::record);
        } catch (Target.Invalid e) {
            // a target that names nothing was refused when the version was validated
        }
    }

    private static final String SELECT = "SELECT v.cv_version_id, v.name, v.job_description_id, j.title AS job_title, v.profile_text, "
            + "CAST(v.entries AS text) AS entries, CAST(v.wording AS text) AS wording, v.created_at, v.updated_at, v.target "
            + "FROM cv_versions v "
            + "LEFT JOIN job_descriptions j ON j.job_description_id = v.job_description_id ";

    public List<Version> list(long userId) {
        return jdbc.query(SELECT + "WHERE v.user_id = ? ORDER BY v.updated_at DESC, v.cv_version_id DESC", this::version, userId);
    }

    public Version get(long userId, long versionId) {
        return jdbc.query(SELECT + "WHERE v.cv_version_id = ? AND v.user_id = ?", this::version, versionId, userId).stream()
                .findFirst().orElseThrow(NotFound::new);
    }

    @Transactional
    public Version create(long userId, Spec spec) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM cv_versions WHERE user_id = ?", Integer.class, userId);
        if (count != null && count >= MAX_VERSIONS) {
            throw new FieldRejectedException("versions", "You have " + MAX_VERSIONS + " CVs, the most there is room for. Delete one "
                    + "to make another.");
        }
        Spec clean = validate(userId, spec);
        Timestamp now = Timestamp.from(clock.instant());
        Long id = jdbc.queryForObject("INSERT INTO cv_versions (user_id, name, job_description_id, profile_text, entries, wording, "
                + "created_at, updated_at, target) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?) "
                + "RETURNING cv_version_id", Long.class, userId, clean.name(), clean.jobDescriptionId(), clean.profile(),
                json.writeValueAsString(clean.entries()), json.writeValueAsString(clean.wording()), now, now,
                clean.target() == null || clean.target().isEmpty() ? null : clean.target());
        noteDirection(clean.target());
        return get(userId, id);
    }

    @Transactional
    public Version update(long userId, long versionId, Spec spec) {
        Version was = get(userId, versionId);
        Spec clean = validate(userId, spec);
        // null keeps the version's target; an empty value clears it
        String target = clean.target() == null ? was.target() : clean.target().isEmpty() ? null : clean.target();
        jdbc.update("UPDATE cv_versions SET name = ?, job_description_id = ?, profile_text = ?, entries = CAST(? AS jsonb), "
                + "wording = CAST(? AS jsonb), updated_at = ?, target = ? WHERE cv_version_id = ? AND user_id = ?", clean.name(),
                clean.jobDescriptionId(), clean.profile(), json.writeValueAsString(clean.entries()),
                json.writeValueAsString(clean.wording()), Timestamp.from(clock.instant()), target, versionId, userId);
        if (target != null && !target.equals(was.target())) {
            noteDirection(target);
        }
        return get(userId, versionId);
    }

    @Transactional
    public void delete(long userId, long versionId) {
        get(userId, versionId);
        jdbc.update("DELETE FROM cv_versions WHERE cv_version_id = ? AND user_id = ?", versionId, userId);
    }

    /**
     * The student's version for a kept job description, made if there is none, holding the whole record (FR-13 rule 7); then the
     * entry is added to it if it is not already there.
     */
    @Transactional
    public Version addToJobVersion(long userId, long jobDescriptionId, String jobTitle, long entryId) {
        Version found = jdbc.query(SELECT + "WHERE v.user_id = ? AND v.job_description_id = ? ORDER BY v.updated_at DESC LIMIT 1",
                this::version, userId, jobDescriptionId).stream().findFirst().orElse(null);
        if (found == null) {
            List<Long> all = new ArrayList<>(record.list(userId).stream().map(Entry::id).toList());
            String name = RecordEntries.cut(jobTitle == null || jobTitle.isBlank() ? "CV for a job" : "CV for " + jobTitle, MAX_NAME);
            return create(userId, new Spec(name, jobDescriptionId, null, all, Map.of()));
        }
        if (found.entries().contains(entryId)) {
            return found;
        }
        List<Long> entries = new ArrayList<>(found.entries());
        entries.add(entryId);
        return update(userId, found.id(), new Spec(found.name(), found.jobDescriptionId(), found.profile(), entries, found.wording()));
    }

    /** The version with its entries resolved in order, each with this version's own lines where it has them. */
    public Document document(long userId, long versionId) {
        Version version = get(userId, versionId);
        Map<Long, Entry> byId = new LinkedHashMap<>();
        record.list(userId).forEach(e -> byId.put(e.id(), e));
        List<Entry> entries = new ArrayList<>();
        for (Long id : version.entries()) {
            Entry e = byId.get(id);
            if (e == null) {
                continue;
            }
            List<String> own = version.wording().get(String.valueOf(id));
            entries.add(own == null ? e : e.withLines(own));
        }
        return new Document(version, entries);
    }

    /** The version's job description's text, or null when it has none or it was deleted. */
    public String jobText(long userId, Version version) {
        return version.jobDescriptionId() == null ? null : jobText(userId, version.jobDescriptionId());
    }

    /** The text of one of the student's own job descriptions, or null when it is not theirs or is gone. */
    public String jobText(long userId, long jobDescriptionId) {
        return jdbc.queryForList("SELECT text FROM job_descriptions WHERE job_description_id = ? AND user_id = ?", String.class,
                jobDescriptionId, userId).stream().findFirst().orElse(null);
    }

    Spec validate(long userId, Spec spec) {
        if (spec == null) {
            throw new FieldRejectedException("name", "Give the CV a name.");
        }
        String name = RecordEntries.oneLine(spec.name());
        if (name.isEmpty()) {
            throw new FieldRejectedException("name", "Give the CV a name, such as the job it is for.");
        }
        if (name.length() > MAX_NAME) {
            throw new FieldRejectedException("name", "At most " + MAX_NAME + " characters.");
        }
        Long job = spec.jobDescriptionId();
        if (job != null) {
            Integer own = jdbc.queryForObject("SELECT count(*) FROM job_descriptions WHERE job_description_id = ? AND user_id = ?",
                    Integer.class, job, userId);
            if (own == null || own == 0) {
                throw new FieldRejectedException("jobDescriptionId", "That job description was not found.");
            }
        }
        String profile = spec.profile() == null ? null : spec.profile().replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").replaceAll("[ \\t]+", " ")
                .strip();
        if (profile != null && profile.isEmpty()) {
            profile = null;
        }
        if (profile != null && profile.length() > MAX_PROFILE) {
            throw new FieldRejectedException("profile", "At most " + MAX_PROFILE + " characters.");
        }
        Set<Long> owned = new LinkedHashSet<>(record.list(userId).stream().map(Entry::id).toList());
        List<Long> entries = new ArrayList<>();
        for (Long id : spec.entries() == null ? List.<Long>of() : spec.entries()) {
            if (id == null || !owned.contains(id)) {
                throw new FieldRejectedException("entries", "One of the entries is not in your record.");
            }
            if (!entries.contains(id)) {
                entries.add(id);
            }
        }
        Map<String, List<String>> wording = new LinkedHashMap<>();
        if (spec.wording() != null) {
            for (Map.Entry<String, List<String>> w : spec.wording().entrySet()) {
                Long id;
                try {
                    id = Long.valueOf(w.getKey());
                } catch (NumberFormatException e) {
                    throw new FieldRejectedException("wording", "One of the reworded entries is not in your record.");
                }
                if (!owned.contains(id)) {
                    throw new FieldRejectedException("wording", "One of the reworded entries is not in your record.");
                }
                List<String> lines = new ArrayList<>();
                for (String line : w.getValue() == null ? List.<String>of() : w.getValue()) {
                    String l = RecordEntries.oneLine(line);
                    if (l.length() > RecordEntries.MAX_LINE) {
                        throw new FieldRejectedException("wording", "A line holds at most " + RecordEntries.MAX_LINE + " characters.");
                    }
                    if (!l.isEmpty()) {
                        lines.add(l);
                    }
                }
                if (lines.size() > RecordEntries.MAX_LINES) {
                    throw new FieldRejectedException("wording", "An entry holds at most " + RecordEntries.MAX_LINES + " lines.");
                }
                wording.put(String.valueOf(id), List.copyOf(lines));
            }
        }
        return new Spec(name, job, profile, List.copyOf(entries), wording, target(spec.target()));
    }

    static final String TARGET_REFUSED = "That career cannot be chosen. Choose one from the list.";

    /**
     * A version's target, checked (Decision 149): null stays null (keep), blank becomes empty (clear), a catalogue career must be
     * active and a direction's profile must exist; a job description is chosen in its own field. Returned prefixed.
     */
    private String target(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.isBlank()) {
            return "";
        }
        Target target;
        try {
            target = Target.parse(raw);
        } catch (Target.Invalid e) {
            throw new FieldRejectedException("target", TARGET_REFUSED);
        }
        if (target.kind() == Target.Kind.JOB || targets == null || targets.resolve(target).isEmpty()) {
            throw new FieldRejectedException("target", TARGET_REFUSED);
        }
        return target.value();
    }

    /** The version's target resolved for a prompt (the profile statement's suggestion, a line's rewrite); empty when it has none. */
    public Optional<Targets.Resolved> target(Version version) {
        if (version.target() == null || targets == null) {
            return Optional.empty();
        }
        try {
            return targets.resolve(Target.parse(version.target()));
        } catch (Target.Invalid e) {
            return Optional.empty();
        }
    }

    private Version version(ResultSet rs, int row) throws SQLException {
        long job = rs.getLong("job_description_id");
        Long jobId = rs.wasNull() ? null : job;
        String target = rs.getString("target");
        Target parsed = null;
        try {
            parsed = Target.parse(target);
        } catch (Target.Invalid e) {
            target = null;
        }
        String title = parsed == null || targets == null ? null : targets.title(parsed).orElse(null);
        return new Version(rs.getLong("cv_version_id"), rs.getString("name"), jobId, rs.getString("job_title"),
                rs.getString("profile_text"), json.readValue(rs.getString("entries"), IDS), json.readValue(rs.getString("wording"), WORDING),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(), target,
                parsed == null ? null : parsed.kind().word(), title);
    }
}
