package com.careerguidance.backend.picture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's second vocabulary (Decision 146): the catalogue grouped into the platform's own <em>fields</em>, each a set of
 * KeSCO-2022 code prefixes, and within each field five to ten <em>strands</em> a student can lean towards (for computing: software and
 * apps, AI and data, security, networks and cloud, hardware and IoT, product and design, systems and support), emerging strands
 * included even where no catalogue career exists yet. Every active career carries one to three strands, the first its main one; a
 * career that spans two fields (bioinformatics, medical devices) carries strands of both.
 *
 * <p>Read once from {@code datasets/field-strands.json}, which the documentation repository's {@code tools/field_strands.py} wrote
 * from the catalogue's own titles and descriptions through the hosted model, once, and gates (step 15 of {@code grow_gate.py}). The
 * thirty kinds of work ({@link WorkKinds}) can tell computing from health but not surgery from radiography: the strands are what the
 * check narrows with once the leading careers sit in one field or two, what the scorer's strand term reads, and what a kept line
 * about a strand names. Not from O*NET and not a published instrument.
 */
public record FieldStrands(String version, List<Field> fields, Map<String, List<String>> careers) {

    public static final String FILE = "field-strands.json";

    /** One field: its identifier, the label a screen shows, the short name a say-back line uses, its code prefixes and its strands. */
    public record Field(String id, String label, String shortName, List<String> prefixes, List<Strand> strands) {
    }

    /** One strand: its identifier ({@code field.slug}), the words a student reads, and a sentence saying what the work is. */
    public record Strand(String id, String label, String sentence, String fieldId) {
    }

    public FieldStrands {
        fields = List.copyOf(fields);
        careers = Map.copyOf(careers);
    }

    public static FieldStrands load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        List<Field> fields = new ArrayList<>();
        Map<String, Strand> byId = new HashMap<>();
        for (JsonNode f : root.required("fields")) {
            String id = f.required("id").asString();
            List<String> prefixes = new ArrayList<>();
            f.required("kesco_prefixes").forEach(p -> prefixes.add(p.asString()));
            List<Strand> strands = new ArrayList<>();
            for (JsonNode s : f.required("strands")) {
                Strand strand = new Strand(s.required("id").asString(), s.required("label").asString(), s.required("sentence").asString(),
                        id);
                if (!strand.id().startsWith(id + ".") || byId.put(strand.id(), strand) != null) {
                    throw new IllegalStateException(file + ": the strand " + strand.id() + " must be " + id + ".slug and listed once");
                }
                strands.add(strand);
            }
            if (strands.isEmpty() || prefixes.isEmpty()) {
                throw new IllegalStateException(file + ": the field " + id + " needs code prefixes and strands");
            }
            fields.add(new Field(id, f.required("label").asString(), f.required("short").asString(), List.copyOf(prefixes),
                    List.copyOf(strands)));
        }
        if (fields.isEmpty() || fields.stream().map(Field::id).distinct().count() != fields.size()) {
            throw new IllegalStateException(file + ": the fields must be named, each once");
        }
        Map<String, List<String>> careers = new LinkedHashMap<>();
        root.required("careers").properties().forEach(entry -> {
            List<String> tags = new ArrayList<>();
            entry.getValue().forEach(t -> tags.add(t.asString()));
            if (tags.isEmpty() || tags.size() > 3 || tags.stream().distinct().count() != tags.size()
                    || tags.stream().anyMatch(t -> !byId.containsKey(t))) {
                throw new IllegalStateException(file + ": the career " + entry.getKey() + " needs one to three strands, each once (" + tags
                        + ")");
            }
            careers.put(entry.getKey(), List.copyOf(tags));
        });
        return new FieldStrands(root.required("version").asString(), fields, careers);
    }

    /** Every strand, in the fields' order. */
    public List<Strand> strands() {
        List<Strand> out = new ArrayList<>();
        fields.forEach(f -> out.addAll(f.strands()));
        return out;
    }

    public List<String> strandIds() {
        return strands().stream().map(Strand::id).toList();
    }

    public Optional<Strand> find(String strandId) {
        return strands().stream().filter(s -> s.id().equals(strandId)).findFirst();
    }

    public Optional<Field> field(String fieldId) {
        return fields.stream().filter(f -> f.id().equals(fieldId)).findFirst();
    }

    /** The field of a strand, by its identifier's prefix; empty for an identifier that is not a strand. */
    public Optional<Field> fieldOfStrand(String strandId) {
        return find(strandId).flatMap(s -> field(s.fieldId()));
    }

    /** The field a KeSCO code places a career in: the first whose prefix the code starts with; null for none. */
    public String fieldOfCode(String kescoCode) {
        if (kescoCode == null) {
            return null;
        }
        for (Field f : fields) {
            for (String prefix : f.prefixes()) {
                if (kescoCode.startsWith(prefix)) {
                    return f.id();
                }
            }
        }
        return null;
    }

    /** The strands a career carries, its main one first; empty for a career the file does not tag. */
    public List<String> strandsOf(String careerId) {
        return careers.getOrDefault(careerId, List.of());
    }

    /** A strand's label with its field's short name, as a line or a reason says it: "AI and data, within computing". */
    public String labelWithField(String strandId) {
        Strand s = find(strandId).orElse(null);
        if (s == null) {
            return strandId;
        }
        return s.label() + ", within " + field(s.fieldId()).map(Field::shortName).orElse(s.fieldId());
    }
}
