package com.careerguidance.backend.careers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The careers rules of a copy's own {@code curation-rules.json}: every value {@code tools/validate_careers.py} reads,
 * and nothing else (Decision 28: one rule file, two implementations; Decision 56, R2). A copy is judged by the
 * rule file it carries, which is also how the shared planted-fault fixture brings its own, smaller caps.
 *
 * <p>Python's regular expressions are Unicode-aware for text by default, so every pattern is compiled with
 * {@link Pattern#UNICODE_CHARACTER_CLASS} (which also makes {@code (?i)} Unicode case-insensitive) to match the
 * validator's behaviour.
 */
public record CareerRules(
        String datasetVersion,
        List<String> columns,
        Pattern careerIdPattern,
        String careerIdPatternText,
        List<String> requiredNonEmpty,
        List<String> statusValues,
        Map<String, Integer> lengthCaps,
        String separator,
        List<String> flagValues,
        Map<String, Pattern> routeFlags,
        List<String> bannedFields,
        Map<String, Pattern> bannedPatterns,
        Pattern datedTrigger,
        Pattern datedYear,
        List<String> provenanceColumns,
        List<String> methodValues,
        Set<String> locatorRequiredFor,
        boolean everyFieldNeedsARow,
        List<String> sourceColumns,
        Map<String, String> industryMap,
        Set<String> disciplines,
        int familyFloor,
        Set<String> floorExceptions,
        List<String> basisValues,
        List<MappedProgramme> mappedProgrammes) {

    public static final String RULES_FILE = "curation-rules.json";

    /** One Strathmore programme area and the families it maps to (Decision 28's coverage rule). */
    public record MappedProgramme(String programme, List<MappedFamily> families) {
    }

    public record MappedFamily(String family, String basis, String evidence) {
    }

    static Pattern compile(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS);
    }

    public static CareerRules load(Path copyDir, JsonMapper json) {
        Path file = copyDir.resolve(RULES_FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
        JsonNode careers = root.required("careers");

        Map<String, Integer> caps = new LinkedHashMap<>();
        careers.required("length_caps").properties().forEach(e -> caps.put(e.getKey(), e.getValue().asInt()));

        JsonNode flagsNode = careers.path("route_flags");
        List<String> flagValues = flagsNode.has("values") ? strings(flagsNode.get("values")) : List.of("true", "false");
        Map<String, Pattern> routeFlags = new LinkedHashMap<>();
        flagsNode.properties().forEach(e -> {
            if (e.getValue().isObject() && e.getValue().has("evidence")) {
                routeFlags.put(e.getKey(), compile(e.getValue().get("evidence").asString()));
            }
        });

        JsonNode banned = careers.path("banned_content");
        List<String> bannedFields = banned.has("fields") ? strings(banned.get("fields")) : List.of();
        Map<String, Pattern> bannedPatterns = new LinkedHashMap<>();
        banned.path("patterns").properties().forEach(e -> bannedPatterns.put(e.getKey(), compile(e.getValue().asString())));
        JsonNode dated = banned.path("dated_claims");
        Pattern datedTrigger = dated.has("trigger") ? compile(dated.get("trigger").asString()) : null;
        Pattern datedYear = dated.has("year") ? compile(dated.get("year").asString()) : null;

        JsonNode provenance = root.required("provenance");
        Map<String, String> industryMap = new HashMap<>();
        root.path("kesco_code_to_industry").path("map").properties()
                .forEach(e -> industryMap.put(e.getKey(), e.getValue().asString()));

        JsonNode coverage = root.required("coverage");
        List<MappedProgramme> mapped = new ArrayList<>();
        for (JsonNode entry : coverage.path("strathmore_programme_areas_mapped")) {
            List<MappedFamily> families = new ArrayList<>();
            for (JsonNode f : entry.path("families")) {
                families.add(new MappedFamily(text(f, "family"), text(f, "basis"), text(f, "evidence")));
            }
            mapped.add(new MappedProgramme(text(entry, "programme"), families));
        }

        String idPattern = careers.required("career_id_pattern").asString();
        return new CareerRules(
                root.required("dataset_version").asString(),
                strings(careers.required("columns")),
                compile(idPattern),
                idPattern,
                strings(careers.required("required_non_empty")),
                strings(careers.required("status_values")),
                caps,
                careers.required("multi_value_separator").asString(),
                flagValues,
                routeFlags,
                bannedFields,
                bannedPatterns,
                datedTrigger,
                datedYear,
                strings(provenance.required("required_columns")),
                strings(provenance.required("method_values")),
                Set.copyOf(strings(provenance.required("locator_required_for"))),
                provenance.path("every_field_needs_a_row").asBoolean(false),
                strings(root.required("sources").required("required_columns")),
                Map.copyOf(industryMap),
                Set.copyOf(strings(root.path("vocabularies").path("related_fields").path("values"))),
                coverage.required("min_careers_per_family").asInt(),
                Set.copyOf(fieldNames(coverage.path("floor_exceptions"))),
                coverage.has("basis_values") ? strings(coverage.get("basis_values")) : List.of(),
                mapped);
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.propertyNames().forEach(names::add);
        return names;
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asString()));
        return List.copyOf(values);
    }

    /** A JSON value as text, or "" when it is missing or null, as Python's {@code str(x.get(k) or "")} gives. */
    private static String text(JsonNode node, String key) {
        JsonNode value = node.path(key);
        return value.isMissingNode() || value.isNull() ? "" : value.asString();
    }
}
