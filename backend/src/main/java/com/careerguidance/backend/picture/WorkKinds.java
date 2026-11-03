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
 * The kinds of work a career and a student are both described in (Decision 102, R-2; v2 plan 6.20), read from
 * {@code datasets/work-kinds.json}, which the documentation repository's {@code tools/career_pictures.py} writes from O*NET's ratings
 * and its gate checks. The order of the kinds is the order of every picture's values. Each kind has a plain label and a sentence
 * written for Kenyan students; {@code interestTypes} names, for each of O*NET's six interest types, the kinds whose values go most
 * with it, so a saved Mini-IP result can be read as weak evidence in the same terms (Decision 102(f)).
 */
public record WorkKinds(List<Kind> kinds, Map<String, List<String>> interestTypes) {

    public static final String FILE = "work-kinds.json";

    /** One kind of work: its identifier, the words a student reads, and a sentence saying what it covers. */
    public record Kind(String id, String label, String sentence) {
    }

    public WorkKinds {
        kinds = List.copyOf(kinds);
        interestTypes = Map.copyOf(interestTypes);
    }

    public static WorkKinds load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        List<Kind> kinds = new ArrayList<>();
        for (JsonNode kind : root.required("kinds")) {
            kinds.add(new Kind(kind.required("id").asString(), kind.required("label").asString(), kind.required("sentence").asString()));
        }
        if (kinds.isEmpty() || kinds.stream().map(Kind::id).distinct().count() != kinds.size()) {
            throw new IllegalStateException(file + ": the kinds of work must be named, each once");
        }
        Map<String, List<String>> types = new LinkedHashMap<>();
        JsonNode interest = root.path("interest_types");
        for (String letter : List.of("R", "I", "A", "S", "E", "C")) {
            List<String> named = new ArrayList<>();
            interest.path(letter).forEach(k -> named.add(k.asString()));
            if (named.stream().anyMatch(k -> kinds.stream().noneMatch(kind -> kind.id().equals(k)))) {
                throw new IllegalStateException(file + ": interest type " + letter + " names a kind that is not listed");
            }
            types.put(letter, List.copyOf(named));
        }
        return new WorkKinds(kinds, types);
    }

    public int size() {
        return kinds.size();
    }

    /** The place of a kind in every picture, or -1 for an identifier that is not a kind. */
    public int indexOf(String id) {
        Integer i = index().get(id);
        return i == null ? -1 : i;
    }

    public Optional<Kind> find(String id) {
        int i = indexOf(id);
        return i < 0 ? Optional.empty() : Optional.of(kinds.get(i));
    }

    public List<String> ids() {
        return kinds.stream().map(Kind::id).toList();
    }

    private Map<String, Integer> index() {
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < kinds.size(); i++) {
            index.put(kinds.get(i).id(), i);
        }
        return index;
    }

    /**
     * A career's picture as the dataset stores it ({@code kind=value;...} in this file's order) read into values; null when it is
     * empty, names a kind out of order, or holds a value that is not a number from 0 to 1.
     */
    public double[] parse(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        String[] pairs = stored.split(";", -1);
        if (pairs.length != kinds.size()) {
            return null;
        }
        double[] values = new double[kinds.size()];
        for (int i = 0; i < pairs.length; i++) {
            int eq = pairs[i].indexOf('=');
            if (eq < 0 || !pairs[i].substring(0, eq).strip().equals(kinds.get(i).id())) {
                return null;
            }
            try {
                values[i] = Double.parseDouble(pairs[i].substring(eq + 1).strip());
            } catch (NumberFormatException e) {
                return null;
            }
            if (!(values[i] >= 0 && values[i] <= 1)) {
                return null;
            }
        }
        return values;
    }

    /** A row of career-pictures.csv as the dataset stores it, or "" when the row lacks a kind. */
    public String stored(Map<String, String> row) {
        List<String> pairs = new ArrayList<>();
        for (Kind kind : kinds) {
            String value = row.get(kind.id());
            if (value == null || value.isBlank()) {
                return "";
            }
            pairs.add(kind.id() + "=" + value.strip());
        }
        return String.join(";", pairs);
    }
}
