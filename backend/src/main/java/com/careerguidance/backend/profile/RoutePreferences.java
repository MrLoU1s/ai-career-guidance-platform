package com.careerguidance.backend.profile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The route preferences a student may tick (Decision 46(b)), read from {@code curation-rules.json}'s
 * {@code recommender.route_preferences} rather than typed here (Decision 28: one rule file, never two copies).
 * The profile's "personal constraints" hold exactly these ids and nothing else; free text is refused.
 *
 * @param ids the preference ids in the rule file's order, which is also the order they are stored in
 */
public record RoutePreferences(List<String> ids) {

    private static final String RULES_FILE = "curation-rules.json";

    public RoutePreferences {
        ids = List.copyOf(ids);
    }

    public static RoutePreferences load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(RULES_FILE);
        JsonNode preferences;
        try {
            preferences = json.readTree(Files.readString(file))
                    .required("recommender").required("route_preferences").required("preferences");
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        List<String> ids = new ArrayList<>();
        preferences.forEach(preference -> ids.add(preference.required("id").asString()));
        if (ids.isEmpty() || ids.size() != ids.stream().distinct().count()) {
            throw new IllegalStateException(RULES_FILE + ": recommender.route_preferences must list at least one "
                    + "preference, each with its own id");
        }
        return new RoutePreferences(ids);
    }

    public boolean isKnown(String id) {
        return ids.contains(id);
    }

    /** What is stored: each ticked preference once, in the rule file's order, whatever order they were sent in. */
    public List<String> normalise(List<String> ticked) {
        return ids.stream().filter(ticked::contains).toList();
    }
}
