package com.careerguidance.backend.careers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.careers.CareersValidator.Problem;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.picture.WorkKinds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the careers dataset into {@code career_records} from the version-controlled copy (FR-07; Decision 28;
 * Decision 56, R2; {@code recommender-sprint-specification.md} Part 2).
 *
 * <p>The whole copy is validated first, with every rule the curation validator applies ({@link CareersValidator}),
 * and then against three rules only the running platform can check:
 * <ol>
 * <li>a career already loaded must still be in the copy: retiring is a status, and a row is never deleted, because
 * {@code recommendation_items} refers to it;</li>
 * <li>a copy whose content differs from what is loaded must carry a new {@code dataset_version}, so a stored
 * ranking's version always names one dataset (P15);</li>
 * <li>every active career has its career-profile document in the copy's knowledge base, naming this dataset
 * version, and no retired or unknown career has one (FR-07 output; curation renders them, this checks them).</li>
 * </ol>
 * Only then is anything written, in one transaction, so the result is all or nothing (UC-07's alternate flow). Logs
 * carry counts and versions only.
 */
public class CareersImporter {

    private static final Logger log = LoggerFactory.getLogger(CareersImporter.class);

    /** The columns compared to decide what changed; also the order they are written in. */
    static final List<String> CONTENT_FIELDS = List.of("kesco_code", "title", "description", "required_skills",
            "related_fields", "industry", "entry_routes", "route_internship", "route_exam", "status", "knowledge", "tools",
            "activities", "picture");

    /** Decision 98, D2: the O*NET extras of each career, written beside careers.csv by tools/occupation_extras.py. */
    static final String EXTRAS_FILE = "occupation-extras.csv";
    static final List<String> EXTRA_FIELDS = List.of("knowledge", "tools", "activities");

    /**
     * Decision 102, R-2: each career's value for every kind of work, written beside careers.csv by tools/career_pictures.py, stored in
     * {@code career_records.picture} as {@code kind=value;...} in work-kinds.json's order.
     */
    static final String PICTURES_FILE = "career-pictures.csv";

    public enum Outcome { APPLIED, NO_CHANGE, REFUSED }

    /**
     * What an import did, for the administrator's report (FR-07 output): identifiers and field names only, never
     * field values, which live in the repository.
     */
    public record Result(Outcome outcome, String versionBefore, String versionAfter, int active, int retired,
            List<String> added, Map<String, List<String>> updated, List<String> retiredNow, List<Problem> errors,
            List<Problem> warnings) {
    }

    /** What an import would do ({@link #plan}); {@code rows} is only filled for an applied import. */
    public record Plan(Outcome outcome, String versionBefore, String versionAfter, List<String> added,
            Map<String, List<String>> updated, List<String> retiredNow, List<Problem> errors, List<Problem> warnings,
            List<Object[]> rows) {
    }

    /** Another import is already running; nothing was changed (Part 2 rule 8). */
    public static class ImportRunningException extends RuntimeException {

        public ImportRunningException() {
            super("An import is already running. Nothing was changed.");
        }
    }

    private final Path datasetsDir;
    private final JsonMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ReentrantLock running = new ReentrantLock();

    public CareersImporter(Path datasetsDir, JsonMapper json, JdbcTemplate jdbc, TransactionTemplate tx) {
        this.datasetsDir = datasetsDir;
        this.json = json;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** Imports the deployed copy, {@code datasets/}. */
    public Result importCopy() {
        return importFrom(datasetsDir);
    }

    /** Imports the copy in {@code copyDir}; the tests point it at planted faults. */
    public Result importFrom(Path copyDir) {
        if (!running.tryLock()) {
            throw new ImportRunningException();
        }
        try {
            Plan plan = plan(copyDir);
            if (plan.outcome() == Outcome.APPLIED) {
                tx.executeWithoutResult(status -> apply(plan));
            }
            Result result = resultOf(plan);
            log.info("Careers import {}: dataset {} -> {}, {} active, {} retired, {} error(s), {} warning(s)",
                    result.outcome(), result.versionBefore(), result.versionAfter(), result.active(),
                    result.retired(), result.errors().size(), result.warnings().size());
            return result;
        } finally {
            running.unlock();
        }
    }

    /**
     * What an import of the copy in {@code copyDir} would do, and nothing done: every rule applied, the changes found,
     * and for an applied import the rows to write. {@link #apply} writes them inside a transaction of the caller's
     * choosing, so the careers can be written together with the knowledge base (FR-07 and FR-08 as one unit).
     */
    public Plan plan(Path copyDir) {
        CareerRules rules = CareerRules.load(copyDir, json);
        CareersValidator.Copy copy = CareersValidator.Copy.read(copyDir);
        CareersValidator.Report report = CareersValidator.validate(rules, copy);

        Map<String, Map<String, String>> loaded = loadedRows();
        String versionBefore = loadedVersion();
        if (!report.passed()) {
            return refusal(versionBefore, report.errors(), report.warnings());
        }

        Map<String, Map<String, String>> incoming = withExtras(CareersValidator.byId(copy.careers()), copyDir);
        List<Problem> errors = new ArrayList<>(pictureProblems(copyDir, incoming));

        // Rule 1: retire, never delete.
        for (String id : loaded.keySet()) {
            if (!incoming.containsKey(id)) {
                errors.add(new Problem(id, "career_id", "is loaded but missing from the copy; a career is retired "
                        + "(status retired), never removed, because stored recommendations refer to it"));
            }
        }

        List<String> added = new ArrayList<>();
        Map<String, List<String>> updated = new LinkedHashMap<>();
        List<String> retiredNow = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> entry : incoming.entrySet()) {
            Map<String, String> before = loaded.get(entry.getKey());
            Map<String, String> after = normalised(entry.getValue());
            if (before == null) {
                added.add(entry.getKey());
                continue;
            }
            List<String> changed = CONTENT_FIELDS.stream().filter(f -> !before.get(f).equals(after.get(f))).toList();
            if (!changed.isEmpty()) {
                updated.put(entry.getKey(), changed);
                if (!"retired".equals(before.get("status")) && "retired".equals(after.get("status"))) {
                    retiredNow.add(entry.getKey());
                }
            }
        }
        boolean contentChanged = !added.isEmpty() || !updated.isEmpty();

        // Rule 2: a change of content needs a change of version.
        if (contentChanged && rules.datasetVersion().equals(versionBefore)) {
            errors.add(new Problem("curation-rules.json", "dataset_version", "the content changed but the version "
                    + "did not: give the copy a new dataset_version, so a stored ranking names one dataset"));
        }

        // Rule 3: career profiles follow the careers.
        errors.addAll(profileProblems(copyDir, rules.datasetVersion(), incoming));

        if (!errors.isEmpty()) {
            return refusal(versionBefore, errors, report.warnings());
        }
        if (!contentChanged && rules.datasetVersion().equals(versionBefore)) {
            return new Plan(Outcome.NO_CHANGE, versionBefore, versionBefore, List.of(), Map.of(), List.of(), List.of(),
                    report.warnings(), List.of());
        }

        List<Object[]> rows = new ArrayList<>();
        for (Map<String, String> row : incoming.values()) {
            Map<String, String> r = normalised(row);
            rows.add(new Object[] {r.get("career_id"), r.get("kesco_code"), r.get("title"), r.get("description"),
                    r.get("required_skills"), r.get("related_fields"), r.get("industry"), r.get("entry_routes"),
                    Boolean.parseBoolean(r.get("route_internship")), Boolean.parseBoolean(r.get("route_exam")),
                    r.get("status"), rules.datasetVersion(), r.get("knowledge"), r.get("tools"), r.get("activities"),
                    r.get("picture")});
        }
        return new Plan(Outcome.APPLIED, versionBefore, rules.datasetVersion(), added, updated, retiredNow, List.of(),
                report.warnings(), rows);
    }

    /** Writes an applied plan's rows. The caller owns the transaction, so this is all or nothing with whatever else it writes. */
    public void apply(Plan plan) {
        if (plan.outcome() != Outcome.APPLIED) {
            return;
        }
        jdbc.batchUpdate("INSERT INTO career_records (career_id, kesco_code, title, description, required_skills, "
                + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version, knowledge, tools, "
                + "activities, picture) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (career_id) DO UPDATE SET "
                + "kesco_code = EXCLUDED.kesco_code, title = EXCLUDED.title, description = EXCLUDED.description, "
                + "required_skills = EXCLUDED.required_skills, related_fields = EXCLUDED.related_fields, "
                + "industry = EXCLUDED.industry, entry_routes = EXCLUDED.entry_routes, "
                + "route_internship = EXCLUDED.route_internship, route_exam = EXCLUDED.route_exam, "
                + "status = EXCLUDED.status, dataset_version = EXCLUDED.dataset_version, knowledge = EXCLUDED.knowledge, "
                + "tools = EXCLUDED.tools, activities = EXCLUDED.activities, picture = EXCLUDED.picture", plan.rows());
    }

    /** The report for a plan, with the counts as they now are in the table (so after {@link #apply}, if it ran). */
    public Result resultOf(Plan plan) {
        Integer active = jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'active'", Integer.class);
        Integer retired = jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'retired'",
                Integer.class);
        return new Result(plan.outcome(), plan.versionBefore(), plan.versionAfter(), active == null ? 0 : active,
                retired == null ? 0 : retired, List.copyOf(plan.added()),
                Collections.unmodifiableMap(new LinkedHashMap<>(plan.updated())), List.copyOf(plan.retiredNow()),
                List.copyOf(plan.errors()), List.copyOf(plan.warnings()));
    }

    /**
     * Rule 3. Read from the copy's own rule file ({@code knowledge_base.generated.career_profile}); a copy whose rule
     * file names no career-profile documents is not checked.
     */
    private List<Problem> profileProblems(Path copyDir, String datasetVersion,
            Map<String, Map<String, String>> incoming) {
        JsonNode spec;
        try {
            spec = json.readTree(Files.readString(copyDir.resolve(CareerRules.RULES_FILE)))
                    .path("knowledge_base").path("generated").path("career_profile");
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the rule file in " + copyDir, e);
        }
        if (spec.isMissingNode()) {
            return List.of();
        }
        String prefix = spec.required("id_prefix").asString();
        String category = spec.required("category").asString();
        Path kb = copyDir.resolve("knowledge-base");
        List<Problem> problems = new ArrayList<>();
        Set<String> registered = new HashSet<>();
        Path register = kb.resolve("documents.csv");
        if (!Files.exists(register)) {
            return List.of(new Problem("knowledge-base/documents.csv", "", "missing file: the career profiles cannot "
                    + "be checked against the careers"));
        }
        for (Map<String, String> doc : Csv.read(read(register))) {
            String id = CareersValidator.get(doc, "document_id");
            if (id.startsWith(prefix) || category.equals(CareersValidator.get(doc, "category"))) {
                registered.add(id);
            }
        }
        Set<String> expected = new HashSet<>();
        for (Map<String, String> row : incoming.values()) {
            String id = CareersValidator.get(row, "career_id").strip();
            if (!"active".equals(CareersValidator.get(row, "status").strip())) {
                continue;
            }
            String docId = prefix + id.toLowerCase(Locale.ROOT);
            expected.add(docId);
            Path file = kb.resolve("documents").resolve(docId + ".md");
            if (!registered.contains(docId) || !Files.exists(file)) {
                problems.add(new Problem(id, "career profile", "the active career has no career-profile document ("
                        + docId + ") in the knowledge base"));
            } else if (!read(file).contains("dataset version " + datasetVersion)) {
                problems.add(new Problem(id, "career profile", docId + " was not generated from dataset version "
                        + datasetVersion + "; regenerate the career profiles"));
            }
        }
        for (String docId : registered) {
            if (!expected.contains(docId)) {
                problems.add(new Problem(docId, "career profile", "a career-profile document for a career that is "
                        + "retired or not in the copy"));
            }
        }
        return problems;
    }

    /**
     * Decision 102, R-2 (item 6B.2): with a pictures file, every active career has a picture of every kind of work, each value 0 to 1,
     * and no two active careers have the same picture, so no tie between careers can be broken by an identifier (N-6). A copy with no
     * pictures file is not checked (the test fixtures that predate it).
     */
    private List<Problem> pictureProblems(Path copyDir, Map<String, Map<String, String>> incoming) {
        if (!Files.exists(copyDir.resolve(PICTURES_FILE))) {
            return List.of();
        }
        if (!Files.exists(copyDir.resolve(WorkKinds.FILE))) {
            return List.of(new Problem(WorkKinds.FILE, "", "missing file: the career pictures cannot be read without the kinds of work"));
        }
        WorkKinds kinds = WorkKinds.load(copyDir, json);
        List<Problem> problems = new ArrayList<>();
        Map<String, String> seen = new HashMap<>();
        for (Map<String, String> row : incoming.values()) {
            String id = CareersValidator.get(row, "career_id").strip();
            if (!"active".equals(CareersValidator.get(row, "status").strip())) {
                continue;
            }
            String picture = CareersValidator.get(row, "picture");
            if (kinds.parse(picture) == null) {
                problems.add(new Problem(id, "picture", "the active career has no picture of every kind of work, each 0 to 1, in "
                        + PICTURES_FILE));
                continue;
            }
            String twin = seen.putIfAbsent(picture, id);
            if (twin != null) {
                problems.add(new Problem(id, "picture", "has the same picture as " + twin + "; no two active careers may be identical"));
            }
        }
        return problems;
    }

    /**
     * The careers with their O*NET extras (Decision 98, D2) added from the copy's {@code occupation-extras.csv}, and their pictures
     * (Decision 102, R-2) from its {@code career-pictures.csv}; a copy without a file, or a career without a row, has them empty.
     */
    private Map<String, Map<String, String>> withExtras(Map<String, Map<String, String>> careers, Path copyDir) {
        Map<String, Map<String, String>> extras = new HashMap<>();
        Path file = copyDir.resolve(EXTRAS_FILE);
        if (Files.exists(file)) {
            for (Map<String, String> row : Csv.read(read(file))) {
                extras.put(CareersValidator.get(row, "career_id").strip(), row);
            }
        }
        Map<String, String> pictures = new HashMap<>();
        Path pictureFile = copyDir.resolve(PICTURES_FILE);
        if (Files.exists(pictureFile) && Files.exists(copyDir.resolve(WorkKinds.FILE))) {
            WorkKinds kinds = WorkKinds.load(copyDir, json);
            for (Map<String, String> row : Csv.read(read(pictureFile))) {
                pictures.put(CareersValidator.get(row, "career_id").strip(), kinds.stored(row));
            }
        }
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        careers.forEach((id, row) -> {
            Map<String, String> merged = new HashMap<>(row);
            Map<String, String> extra = extras.getOrDefault(id, Map.of());
            for (String field : EXTRA_FIELDS) {
                merged.put(field, CareersValidator.get(extra, field).strip());
            }
            merged.put("picture", pictures.getOrDefault(id.strip(), ""));
            out.put(id, merged);
        });
        return out;
    }

    /** The values as stored: text exactly as in the file, the identifier, flags and status stripped. */
    private static Map<String, String> normalised(Map<String, String> row) {
        Map<String, String> r = new HashMap<>();
        for (String f : CONTENT_FIELDS) {
            r.put(f, CareersValidator.get(row, f));
        }
        r.put("career_id", CareersValidator.get(row, "career_id").strip());
        r.put("route_internship", CareersValidator.get(row, "route_internship").strip());
        r.put("route_exam", CareersValidator.get(row, "route_exam").strip());
        r.put("status", CareersValidator.get(row, "status").strip());
        return r;
    }

    private Map<String, Map<String, String>> loadedRows() {
        Map<String, Map<String, String>> rows = new LinkedHashMap<>();
        jdbc.query("SELECT career_id, kesco_code, title, description, required_skills, related_fields, industry, "
                + "entry_routes, route_internship, route_exam, status, knowledge, tools, activities, picture FROM career_records "
                + "ORDER BY career_id", rs -> {
                    Map<String, String> row = new HashMap<>();
                    for (String f : CONTENT_FIELDS) {
                        row.put(f, rs.getString(f));
                    }
                    row.put("route_internship", Boolean.toString(rs.getBoolean("route_internship")));
                    row.put("route_exam", Boolean.toString(rs.getBoolean("route_exam")));
                    rows.put(rs.getString("career_id"), row);
                });
        return rows;
    }

    /** The version every loaded row carries (an import writes all rows), or null when nothing is loaded. */
    private String loadedVersion() {
        List<String> versions = jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class);
        if (versions.size() > 1) {
            throw new IllegalStateException("career_records holds more than one dataset_version: " + versions);
        }
        return versions.isEmpty() ? null : versions.get(0);
    }

    private Plan refusal(String versionBefore, List<Problem> errors, List<Problem> warnings) {
        return new Plan(Outcome.REFUSED, versionBefore, versionBefore, List.of(), Map.of(), List.of(), errors, warnings,
                List.of());
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }
}
