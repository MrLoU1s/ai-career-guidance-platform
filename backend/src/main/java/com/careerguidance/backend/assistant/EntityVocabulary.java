package com.careerguidance.backend.assistant;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The names the assistant can recognise (design record, item U2): the active careers of the dataset with the other names
 * students use for them, and the skills careers require. Read from the database at each turn, so a careers import shows
 * at once; eighteen short rows cost about a millisecond, far less than the turn. The other names come from
 * {@code datasets/assistant/career-aliases.json}, read once at start-up.
 */
public class EntityVocabulary {

    private static final Logger log = LoggerFactory.getLogger(EntityVocabulary.class);

    /** The linker for the careers as they are now, and each career's title for the search text it adds. */
    public record Snapshot(EntityLinker linker, Map<String, String> titles) {
    }

    private final JdbcTemplate jdbc;
    private final Map<String, List<String>> aliases;
    private final Set<String> warned = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public EntityVocabulary(JdbcTemplate jdbc, Map<String, List<String>> aliases) {
        this.jdbc = jdbc;
        this.aliases = aliases;
    }

    public static Map<String, List<String>> loadAliases(Path file, JsonMapper json) {
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.assistant.entities.aliases-file", e);
        }
        Map<String, List<String>> aliases = new LinkedHashMap<>();
        for (var entry : root.required("aliases").properties()) {
            List<String> names = new ArrayList<>();
            entry.getValue().forEach(name -> names.add(name.asString()));
            aliases.put(entry.getKey(), List.copyOf(names));
        }
        return Map.copyOf(aliases);
    }

    public Snapshot current() {
        List<EntityLinker.Career> careers = new ArrayList<>();
        Map<String, String> titles = new LinkedHashMap<>();
        Set<String> skills = new LinkedHashSet<>();
        jdbc.query("SELECT career_id, title, required_skills FROM career_records WHERE status = 'active' "
                + "ORDER BY career_id", rs -> {
                    String id = rs.getString("career_id");
                    careers.add(new EntityLinker.Career(id, rs.getString("title"), aliases.getOrDefault(id, List.of())));
                    titles.put(id, rs.getString("title"));
                    for (String skill : rs.getString("required_skills").split(";")) {
                        if (!skill.isBlank()) {
                            skills.add(skill.strip());
                        }
                    }
                });
        aliases.keySet().stream().filter(id -> !titles.containsKey(id) && warned.add(id)).forEach(id -> log.warn(
                "career-aliases names {}, which is not an active career in the dataset; its names are ignored", id));
        return new Snapshot(new EntityLinker(careers, new ArrayList<>(skills)), titles);
    }
}
