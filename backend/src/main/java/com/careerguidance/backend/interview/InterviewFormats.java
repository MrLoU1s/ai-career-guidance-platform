package com.careerguidance.backend.interview;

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
 * How each field interviews (v2 plan 6.11, I1; Decision 99): the gated catalogue {@code interview/formats.json}, checked by the
 * documentation repository's {@code tools/interview_formats.py --check}. A career's field is its KeSCO sub-major group, the first two
 * digits of its code, and every career of a field gets that field's formats by rule; no career is tuned by hand.
 */
public final class InterviewFormats {

    static final String FILE = "interview/formats.json";

    /** The four kinds of question a blueprint mixes. */
    static final List<String> TYPES = List.of("motivation", "behavioural", "technical", "situational");

    /** One source, as the catalogue cites it. */
    public record Source(String id, String title, String publisher, String url, String checkedOn) {
    }

    /**
     * One format.
     *
     * @param method {@code present-past-future}, {@code star}, {@code strength-evidence-value} or {@code steps}
     * @param kenya Kenyan practice, offered only when {@code when} holds
     */
    public record Format(String id, String name, String type, String method, String asks, List<String> steps, String example,
            boolean kenya, String when, List<String> sources) {
    }

    /** A field: its formats, and the Kenyan practice it may add. */
    public record Field(String code, String name, List<Format> formats, List<Format> kenya) {

        /** Every format a question of this field may use. */
        public List<Format> all() {
            List<Format> all = new ArrayList<>(formats);
            all.addAll(kenya);
            return all;
        }

        public Optional<Format> format(String id) {
            return all().stream().filter(f -> f.id().equals(id)).findFirst();
        }
    }

    private final Map<String, Format> formats;
    private final Map<String, Field> fields;
    private final Map<String, Source> sources;
    private final String version;

    InterviewFormats(Map<String, Format> formats, Map<String, Field> fields, Map<String, Source> sources, String version) {
        this.formats = Map.copyOf(formats);
        this.fields = Map.copyOf(fields);
        this.sources = Map.copyOf(sources);
        this.version = version;
    }

    public static InterviewFormats load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        try {
            return parse(json.readTree(Files.readString(file)), file.toString());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
    }

    static InterviewFormats parse(JsonNode root, String name) {
        Map<String, Source> sources = new LinkedHashMap<>();
        for (JsonNode s : root.required("sources")) {
            sources.put(s.required("id").asString(), new Source(s.required("id").asString(), s.required("title").asString(),
                    s.required("publisher").asString(), s.required("url").asString(), s.required("checked_on").asString()));
        }
        Map<String, Format> formats = new LinkedHashMap<>();
        for (JsonNode f : root.required("formats")) {
            List<String> cited = strings(f.required("sources"));
            for (String id : cited) {
                if (!sources.containsKey(id)) {
                    throw new IllegalStateException(name + ": the format " + f.path("id").asString() + " cites " + id + ", which is not listed");
                }
            }
            String type = f.required("type").asString();
            if (!TYPES.contains(type)) {
                throw new IllegalStateException(name + ": " + type + " is not a kind of question");
            }
            formats.put(f.required("id").asString(), new Format(f.required("id").asString(), f.required("name").asString(), type,
                    f.required("method").asString(), f.required("asks").asString(), strings(f.required("steps")),
                    f.required("example").asString(), f.path("kenya").asBoolean(false), f.path("when").asString(""), cited));
        }
        Map<String, Field> fields = new LinkedHashMap<>();
        for (JsonNode g : root.required("groups")) {
            List<Format> own = new ArrayList<>();
            for (String id : strings(g.required("formats"))) {
                own.add(required(formats, id, name));
            }
            List<Format> kenya = new ArrayList<>();
            for (String id : strings(g.path("kenya"))) {
                kenya.add(required(formats, id, name));
            }
            fields.put(g.required("code").asString(), new Field(g.required("code").asString(), g.required("name").asString(),
                    List.copyOf(own), List.copyOf(kenya)));
        }
        if (fields.isEmpty()) {
            throw new IllegalStateException(name + " holds no fields");
        }
        return new InterviewFormats(formats, fields, sources, root.required("version").asString());
    }

    private static Format required(Map<String, Format> formats, String id, String name) {
        Format f = formats.get(id);
        if (f == null) {
            throw new IllegalStateException(name + ": the format " + id + " does not exist");
        }
        return f;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            out.add(n.asString());
        }
        return List.copyOf(out);
    }

    /** The field of a career by its KeSCO code; empty for a code whose sub-major group has no entry (the gate refuses one). */
    public Optional<Field> fieldOf(String kescoCode) {
        if (kescoCode == null || kescoCode.length() < 2) {
            return Optional.empty();
        }
        return Optional.ofNullable(fields.get(kescoCode.substring(0, 2)));
    }

    public Optional<Format> format(String id) {
        return Optional.ofNullable(id == null ? null : formats.get(id));
    }

    public Optional<Source> source(String id) {
        return Optional.ofNullable(sources.get(id));
    }

    public String version() {
        return version;
    }
}
