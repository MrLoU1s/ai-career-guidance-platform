package com.careerguidance.backend.careers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.careerguidance.backend.knowledge.Csv;

/**
 * The run-time half of Decision 28's "one rule file, two implementations": a port of {@code validate()} in the
 * documentation repository's {@code tools/validate_careers.py}, check for check, reading every rule from the copy's
 * own {@link CareerRules}. Both implementations are held to the same planted faults
 * ({@code datasets/fixtures/careers-invalid}: 30 errors, 0 warnings), so a copy the curation validator rejects cannot
 * be loaded (Decision 56, R2).
 *
 * <p>An error refuses an import; a warning is reported and refuses nothing, exactly as the validator's exit code
 * treats them. Messages follow the validator's wording so the two reports can be read side by side.
 */
public final class CareersValidator {

    private CareersValidator() {
    }

    /** One finding: the record it concerns (a career, or a file and line), the field, and what is wrong. */
    public record Problem(String record, String field, String message) {

        @Override
        public String toString() {
            return record + (field.isEmpty() ? "" : " / " + field) + ": " + message;
        }
    }

    public record Report(List<Problem> errors, List<Problem> warnings) {

        public boolean passed() {
            return errors.isEmpty();
        }
    }

    /** The three files a careers copy consists of, as read; a missing file is recorded rather than thrown. */
    public record Copy(List<String> careersHeader, List<Map<String, String>> careers, List<String> provenanceHeader,
            List<Map<String, String>> provenance, List<String> sourcesHeader, List<Map<String, String>> sources,
            List<Problem> unreadable) {

        public static Copy read(Path dir) {
            List<Problem> unreadable = new ArrayList<>();
            Table careers = Table.read(dir, "careers.csv", unreadable);
            Table provenance = Table.read(dir, "provenance.csv", unreadable);
            Table sources = Table.read(dir, "sources.csv", unreadable);
            return new Copy(careers.header, careers.rows, provenance.header, provenance.rows, sources.header,
                    sources.rows, unreadable);
        }
    }

    private record Table(List<String> header, List<Map<String, String>> rows) {

        static Table read(Path dir, String name, List<Problem> unreadable) {
            Path file = dir.resolve(name);
            if (!Files.exists(file)) {
                unreadable.add(new Problem(name, "", "missing file: " + name));
                return new Table(null, List.of());
            }
            try {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                List<Map<String, String>> rows = Csv.read(content);
                List<String> header = headerOf(content);
                return new Table(header, rows);
            } catch (IOException e) {
                throw new UncheckedIOException("cannot read " + file, e);
            } catch (IllegalArgumentException e) {
                unreadable.add(new Problem(name, "", "cannot be read as CSV: " + e.getMessage()));
                return new Table(null, List.of());
            }
        }

        /** The header as Python's {@code csv.DictReader} reads it: the first record, quotes honoured. */
        private static List<String> headerOf(String content) {
            List<List<String>> records = Csv.records(content);
            return records.isEmpty() ? null : List.copyOf(records.get(0));
        }
    }

    public static Report validate(CareerRules rules, Copy copy) {
        List<Problem> errors = new ArrayList<>(copy.unreadable());
        List<Problem> warnings = new ArrayList<>();

        boolean headerOk = checkHeader(copy.careersHeader(), rules.columns(), "careers.csv", errors);
        checkHeader(copy.provenanceHeader(), rules.provenanceColumns(), "provenance.csv", errors);
        checkHeader(copy.sourcesHeader(), rules.sourceColumns(), "sources.csv", errors);

        Set<String> knownSources = new HashSet<>();
        for (Map<String, String> s : copy.sources()) {
            if (!get(s, "source_id").isEmpty()) {
                knownSources.add(get(s, "source_id"));
            }
        }
        String sep = rules.separator().strip();

        // ---- careers.csv ------------------------------------------------------------------------------------
        Set<String> seenIds = new HashSet<>();
        Map<String, Integer> families = new HashMap<>();
        if (headerOk) {
            int line = 1;
            for (Map<String, String> row : copy.careers()) {
                line++;
                String cid = get(row, "career_id").strip();
                String where = "careers.csv line " + line + " (" + (cid.isEmpty() ? "no id" : cid) + ")";

                if (!rules.careerIdPattern().matcher(cid).lookingAt()) {
                    errors.add(new Problem(where, "career_id", "career_id does not match " + rules.careerIdPatternText()));
                }
                if (seenIds.contains(cid)) {
                    errors.add(new Problem(where, "career_id", "duplicate career_id"));
                }
                seenIds.add(cid);

                for (String field : rules.requiredNonEmpty()) {
                    if (get(row, field).strip().isEmpty()) {
                        errors.add(new Problem(where, field, field + " is empty"));
                    }
                }

                String status = get(row, "status").strip();
                if (!status.isEmpty() && !rules.statusValues().contains(status)) {
                    errors.add(new Problem(where, "status", "status '" + status + "' not in " + rules.statusValues()));
                }

                for (Map.Entry<String, Integer> cap : rules.lengthCaps().entrySet()) {
                    String value = get(row, cap.getKey());
                    int length = value.codePointCount(0, value.length()); // Python's len() counts code points
                    if (length > cap.getValue()) {
                        errors.add(new Problem(where, cap.getKey(),
                                cap.getKey() + " is " + length + " chars, cap is " + cap.getValue()));
                    }
                }

                for (String field : List.of("required_skills", "related_fields", "entry_routes")) {
                    String value = get(row, field);
                    if (!value.isEmpty() && !value.contains(sep) && value.contains(",")) {
                        warnings.add(new Problem(where, field,
                                field + " uses commas but not '" + rules.separator() + "' - check the separator"));
                    }
                }

                String kesco = get(row, "kesco_code").strip();
                String industry = get(row, "industry").strip();
                if (!rules.industryMap().isEmpty()) {
                    String expected = rules.industryMap().get(kesco);
                    if (expected == null) {
                        errors.add(new Problem(where, "kesco_code",
                                "kesco_code '" + kesco + "' is not in kesco_code_to_industry"));
                    } else if (!industry.equals(expected)) {
                        errors.add(new Problem(where, "industry", "industry '" + industry + "' was typed; the code "
                                + kesco + " derives '" + expected + "'"));
                    }
                } else if (!industry.isEmpty()) {
                    warnings.add(new Problem(where, "industry",
                            "industry cannot be checked - kesco_code_to_industry is empty"));
                }

                if (!rules.disciplines().isEmpty()) {
                    for (String value : split(get(row, "related_fields"), sep)) {
                        if (!rules.disciplines().contains(value)) {
                            errors.add(new Problem(where, "related_fields",
                                    "related_fields value '" + value + "' is not in the discipline vocabulary"));
                        }
                    }
                } else if (!get(row, "related_fields").strip().isEmpty()) {
                    warnings.add(new Problem(where, "related_fields",
                            "related_fields cannot be checked - the vocabulary is empty"));
                }

                for (String field : rules.bannedFields()) {
                    String value = get(row, field);
                    for (Map.Entry<String, Pattern> banned : rules.bannedPatterns().entrySet()) {
                        Matcher hit = banned.getValue().matcher(value);
                        if (hit.find()) {
                            errors.add(new Problem(where, field,
                                    field + " contains " + banned.getKey() + " wording ('" + hit.group() + "')"));
                        }
                    }
                    if (rules.datedTrigger() != null) {
                        Matcher trigger = rules.datedTrigger().matcher(value);
                        if (trigger.find() && !rules.datedYear().matcher(value).find()) {
                            errors.add(new Problem(where, field, field + " makes a grade or cut-off claim with no "
                                    + "year, so no dated source (" + trigger.group() + ")"));
                        }
                    }
                }

                // Decision 46: a route flag is derived from entry_routes, so it must agree with it both ways.
                String routes = get(row, "entry_routes");
                for (Map.Entry<String, Pattern> flag : rules.routeFlags().entrySet()) {
                    String value = get(row, flag.getKey()).strip();
                    if (value.isEmpty()) {
                        continue; // required_non_empty already reports it
                    }
                    if (!rules.flagValues().contains(value)) {
                        errors.add(new Problem(where, flag.getKey(),
                                flag.getKey() + " '" + value + "' is not one of " + rules.flagValues()));
                        continue;
                    }
                    Matcher hit = flag.getValue().matcher(routes);
                    boolean found = hit.find();
                    if (value.equals("true") && !found) {
                        errors.add(new Problem(where, flag.getKey(), flag.getKey()
                                + " is true but entry_routes names no such step; the flag is derived, never typed"));
                    } else if (value.equals("false") && found) {
                        errors.add(new Problem(where, flag.getKey(), flag.getKey() + " is false but entry_routes names "
                                + "the step ('" + hit.group() + "'); derive the flag from the route"));
                    }
                }

                if (!kesco.isEmpty()) {
                    families.merge(kesco.substring(0, Math.min(2, kesco.length())), 1, Integer::sum);
                }
            }
        }

        // Decision 98, D4: no two active careers share a description (a look-alike the curation gate refuses too). Compared without
        // case or punctuation, so a copy that differs only in a comma is still the same text.
        if (headerOk) {
            Map<String, List<String>> byDescription = new HashMap<>();
            for (Map<String, String> row : copy.careers()) {
                if ("active".equals(get(row, "status").strip()) && !get(row, "description").isBlank()) {
                    String key = get(row, "description").toLowerCase(Locale.ROOT).replaceAll("\\W+", " ").strip();
                    byDescription.computeIfAbsent(key, k -> new ArrayList<>()).add(get(row, "career_id").strip());
                }
            }
            for (List<String> ids : byDescription.values()) {
                if (ids.size() > 1) {
                    errors.add(new Problem(String.join(", ", ids), "description",
                            "these active careers share one description; each needs its own (Decision 98, D4)"));
                }
            }
        }

        // ---- provenance.csv ---------------------------------------------------------------------------------
        Map<String, Set<String>> provIndex = new HashMap<>();
        int line = 1;
        for (Map<String, String> row : copy.provenance()) {
            line++;
            String cid = get(row, "career_id").strip();
            String field = get(row, "field").strip();
            String where = "provenance.csv line " + line + " (" + (cid.isEmpty() ? "no id" : cid) + "/"
                    + (field.isEmpty() ? "no field" : field) + ")";
            provIndex.computeIfAbsent(cid, k -> new HashSet<>()).add(field);

            if (!cid.isEmpty() && !seenIds.contains(cid)) {
                errors.add(new Problem(where, field, "provenance for a career_id that is not in careers.csv"));
            }
            String method = get(row, "method").strip();
            if (!method.isEmpty() && !rules.methodValues().contains(method)) {
                errors.add(new Problem(where, field, "method '" + method + "' not in " + rules.methodValues()));
            }
            String sid = get(row, "source_id").strip();
            if (sid.isEmpty()) {
                errors.add(new Problem(where, field, "source_id is empty"));
            } else if (!knownSources.isEmpty() && !knownSources.contains(sid)) {
                errors.add(new Problem(where, field, "source_id '" + sid + "' is not in sources.csv"));
            }
            if (rules.locatorRequiredFor().contains(field) && get(row, "locator").strip().isEmpty()) {
                errors.add(new Problem(where, field, "a locator is required for this field"));
            }
            for (String name : List.of("verified_by", "verified_on")) {
                if (get(row, name).strip().isEmpty()) {
                    errors.add(new Problem(where, field, name + " is empty"));
                }
            }
            String aiAssisted = get(row, "ai_assisted").strip().toLowerCase(Locale.ROOT);
            if (!Set.of("true", "false", "yes", "no", "0", "1").contains(aiAssisted)) {
                errors.add(new Problem(where, field, "ai_assisted '" + aiAssisted + "' is not a boolean"));
            }
        }

        if (rules.everyFieldNeedsARow() && headerOk) {
            List<String> provenanced = rules.columns().stream()
                    .filter(c -> !c.equals("career_id") && !c.equals("status") && !rules.routeFlags().containsKey(c))
                    .toList();
            for (String cid : new TreeSet<>(seenIds)) {
                Set<String> have = provIndex.getOrDefault(cid, Set.of());
                List<String> missing = provenanced.stream().filter(f -> !have.contains(f)).toList();
                if (!missing.isEmpty()) {
                    errors.add(new Problem(cid, String.join(", ", missing),
                            "no provenance row for " + String.join(", ", missing)));
                }
            }
            // A route flag cites a source only when true: false is the absence of a recorded fact, not a fact.
            for (Map<String, String> row : copy.careers()) {
                String cid = get(row, "career_id").strip();
                for (String flag : rules.routeFlags().keySet()) {
                    String value = get(row, flag).strip();
                    boolean cited = provIndex.getOrDefault(cid, Set.of()).contains(flag);
                    if (value.equals("true") && !cited) {
                        errors.add(new Problem(cid, flag, flag + " is true but has no provenance row"));
                    } else if (value.equals("false") && cited) {
                        errors.add(new Problem(cid, flag,
                                flag + " is false but has a provenance row; a false flag cites nothing"));
                    }
                }
            }
        }

        // ---- sources.csv ------------------------------------------------------------------------------------
        line = 1;
        for (Map<String, String> row : copy.sources()) {
            line++;
            String id = get(row, "source_id");
            String where = "sources.csv line " + line + " (" + (id.isEmpty() ? "no id" : id) + ")";
            if (get(row, "licence_terms_quoted").strip().isEmpty()) {
                errors.add(new Problem(where, "licence_terms_quoted", "licence_terms_quoted is empty - Decision 28 "
                        + "requires the terms read from the source and quoted, not assumed"));
            }
            String required = get(row, "attribution_required").strip().toLowerCase(Locale.ROOT);
            if (Set.of("true", "yes", "1").contains(required) && get(row, "attribution_text").strip().isEmpty()) {
                errors.add(new Problem(where, "attribution_text", "attribution is required but attribution_text is empty"));
            }
        }

        // ---- coverage ---------------------------------------------------------------------------------------
        int floor = rules.familyFloor();
        for (Map.Entry<String, Integer> family : new java.util.TreeMap<>(families).entrySet()) {
            if (family.getValue() < floor && !rules.floorExceptions().contains(family.getKey())) {
                warnings.add(new Problem("family " + family.getKey(), "", "family " + family.getKey() + " has "
                        + family.getValue() + " career(s); the floor is " + floor));
            }
        }
        if (!copy.careers().isEmpty() && rules.mappedProgrammes().isEmpty()) {
            warnings.add(new Problem("coverage map", "", "no Strathmore programme area is mapped to a family, so the "
                    + "coverage rule cannot be checked"));
        }
        int entryNumber = 0;
        for (CareerRules.MappedProgramme entry : rules.mappedProgrammes()) {
            entryNumber++;
            String label = "coverage map entry " + entryNumber + " ("
                    + (entry.programme().isEmpty() ? "no programme name" : entry.programme()) + ")";
            if (entry.programme().isEmpty()) {
                errors.add(new Problem(label, "programme", "programme name is empty"));
            }
            if (entry.families().isEmpty()) {
                errors.add(new Problem(label, "families", "the programme is mapped to no family"));
            }
            for (CareerRules.MappedFamily f : entry.families()) {
                int count = families.getOrDefault(f.family(), 0);
                if (count < floor) {
                    errors.add(new Problem(label, "family", "family '" + f.family() + "' is not covered - it has "
                            + count + " career(s), the floor is " + floor));
                }
                if (!rules.basisValues().isEmpty() && !rules.basisValues().contains(f.basis())) {
                    errors.add(new Problem(label, "basis",
                            "basis '" + f.basis() + "' is not in " + rules.basisValues()));
                }
                if (f.evidence().strip().isEmpty()) {
                    errors.add(new Problem(label, "evidence", "family '" + f.family() + "' has no evidence"));
                }
            }
        }

        return new Report(List.copyOf(errors), List.copyOf(warnings));
    }

    private static boolean checkHeader(List<String> actual, List<String> expected, String file, List<Problem> errors) {
        if (actual == null) {
            return false;
        }
        if (!actual.equals(expected)) {
            errors.add(new Problem(file, "header", file + " header mismatch: expected " + String.join(",", expected)
                    + "; found " + String.join(",", actual)));
            return false;
        }
        return true;
    }

    /** A field's value, or "" when the column is absent: Python's {@code row.get(field) or ""}. */
    static String get(Map<String, String> row, String field) {
        String value = row.get(field);
        return value == null ? "" : value;
    }

    /** A multi-value field's values: split on the separator, each stripped, empty ones dropped. */
    static List<String> split(String value, String separator) {
        List<String> values = new ArrayList<>();
        for (String part : value.split(Pattern.quote(separator), -1)) {
            if (!part.strip().isEmpty()) {
                values.add(part.strip());
            }
        }
        return values;
    }

    /** The rows keyed by career id, in file order; for the importer, after validation has passed. */
    static Map<String, Map<String, String>> byId(List<Map<String, String>> careers) {
        Map<String, Map<String, String>> rows = new LinkedHashMap<>();
        careers.forEach(row -> rows.put(get(row, "career_id").strip(), row));
        return rows;
    }
}
