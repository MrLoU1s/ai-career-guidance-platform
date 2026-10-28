package com.careerguidance.backend.cvcoaching;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The gated catalogue of open Kenyan data a gap project may be built on (Decision 97, C4; {@code coaching/open-data.json}, checked
 * by the documentation repository's {@code tools/open_data_catalogue.py --check}). A project that names an entry not here loses the
 * name; an entry is shown with its publisher's address, which is its citation.
 */
public final class OpenDataCatalogue {

    static final String FILE = "coaching/open-data.json";

    public record Entry(String id, String name, String publisher, String url, String holds, String formats, String suits,
            String checkedOn) {
    }

    private final Map<String, Entry> entries;
    private final String version;

    OpenDataCatalogue(List<Entry> entries, String version) {
        Map<String, Entry> byId = new LinkedHashMap<>();
        entries.forEach(e -> byId.put(e.id(), e));
        this.entries = Map.copyOf(byId);
        this.version = version;
    }

    public static OpenDataCatalogue load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        try {
            JsonNode root = json.readTree(Files.readString(file));
            List<Entry> entries = new ArrayList<>();
            for (JsonNode e : root.required("entries")) {
                entries.add(new Entry(e.required("id").asString(), e.required("name").asString(), e.required("publisher").asString(),
                        e.required("url").asString(), e.required("holds").asString(), e.required("formats").asString(),
                        e.required("suits").asString(), e.required("checked_on").asString()));
            }
            if (entries.isEmpty()) {
                throw new IllegalStateException(file + " holds no entries");
            }
            return new OpenDataCatalogue(entries, root.required("version").asString());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
    }

    public Optional<Entry> find(String id) {
        return Optional.ofNullable(id == null ? null : entries.get(id.strip()));
    }

    public List<Entry> all() {
        return entries.values().stream().sorted((a, b) -> a.id().compareTo(b.id())).toList();
    }

    public String version() {
        return version;
    }

    /** The catalogue as the project step's prompt shows it: one line an entry, its id first. */
    String block() {
        StringBuilder text = new StringBuilder("[catalogue]\n");
        for (Entry e : all()) {
            text.append(e.id()).append(": ").append(e.name()).append(". Holds ").append(e.holds()).append(". Formats: ")
                    .append(e.formats()).append(". Suits ").append(e.suits()).append(".\n");
        }
        return text.append("[/catalogue]").toString();
    }
}
