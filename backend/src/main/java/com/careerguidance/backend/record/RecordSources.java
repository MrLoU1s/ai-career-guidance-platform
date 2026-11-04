package com.careerguidance.backend.record;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.record.RecordEntries.Entry;
import com.careerguidance.backend.record.RecordEntries.NotFound;

import tools.jackson.databind.json.JsonMapper;

/**
 * Where the record is filled from besides the form (FR-13 rules 6 and 7): the projects CV coaching proposed ("Add to my CV") and the
 * stories the student kept in memory. Both read only the caller's own rows; another student's run is {@link NotFound}.
 */
public class RecordSources {

    /** What "Add to my CV" did: the entry, and the job's version it was added to, if the run was for a kept job description. */
    public record Added(Entry entry, CvVersions.Version version) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final RecordEntries record;
    private final CvVersions versions;
    private final MemoryStore memory;

    public RecordSources(JdbcTemplate jdbc, JsonMapper json, RecordEntries record, CvVersions versions, MemoryStore memory) {
        this.jdbc = jdbc;
        this.json = json;
        this.record = record;
        this.versions = versions;
        this.memory = memory;
    }

    /**
     * "Add to my CV" on project {@code index} of one of the student's coaching runs (FR-13 rule 7): saved as a project with status
     * suggested, its CV line as its line and the requirement it serves; added to the job's version too when the run was for a kept job
     * description. The same project pressed twice is saved once.
     */
    @Transactional
    @SuppressWarnings("unchecked")
    public Added fromCoaching(long userId, long coachingRunId, int index) {
        Map<String, Object> row = jdbc.queryForList("SELECT job_description_id, job_title, CAST(parts AS text) AS parts FROM coaching_runs "
                + "WHERE coaching_run_id = ? AND user_id = ?", coachingRunId, userId).stream().findFirst().orElseThrow(NotFound::new);
        Map<String, Object> parts = json.readValue((String) row.get("parts"), Map.class);
        List<Map<String, Object>> projects = items(parts.get("projects"));
        if (index < 0 || index >= projects.size()) {
            throw new NotFound();
        }
        Map<String, Object> project = projects.get(index);
        String title = RecordEntries.cut(String.valueOf(project.getOrDefault("title", "")), RecordEntries.MAX_TITLE);
        String line = RecordEntries.cut(String.valueOf(project.getOrDefault("cvLine", "")), RecordEntries.MAX_LINE);
        String requirement = null;
        Object forId = project.get("requirement");
        for (Map<String, Object> r : items(parts.get("requirements"))) {
            if (forId != null && forId.equals(r.get("id"))) {
                requirement = String.valueOf(r.get("text"));
            }
        }
        Entry entry = record.list(userId).stream().filter(e -> "coaching".equals(e.source()) && e.title().equals(title)).findFirst()
                .orElse(null);
        if (entry == null) {
            entry = record.create(userId, new RecordEntries.Input("project", title, null, null, null,
                    line.isEmpty() ? List.of() : List.of(line), null, "suggested"), "coaching", requirement);
        }
        CvVersions.Version version = null;
        if (row.get("job_description_id") instanceof Number job) {
            String jobTitle = (String) row.get("job_title");
            version = versions.addToJobVersion(userId, job.longValue(), jobTitle, entry.id());
        }
        return new Added(entry, version);
    }

    /** The stories the student kept in memory (Decision 99(f)), offered for the record; nothing is added until they save one. */
    public List<Map<String, Object>> stories(long userId) {
        if (!memory.enabled(userId)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Memory m : memory.usable(userId)) {
            if (m.kind() == Memory.Kind.STORY) {
                Map<String, Object> story = new LinkedHashMap<>();
                story.put("memoryId", m.id());
                story.put("text", m.content());
                out.add(story);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Object part) {
        if (part instanceof Map<?, ?> map && map.get("items") instanceof List<?> list) {
            return list.stream().filter(Map.class::isInstance).map(m -> (Map<String, Object>) m).toList();
        }
        return List.of();
    }
}
