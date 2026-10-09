package com.careerguidance.backend.datasets;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.recommendation.CareerRanking;

import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-07 and FR-08 as the administrator and the start-up run them (UC-07, UC-08; Decision 54; Decision 56, R5): the
 * careers dataset and the knowledge base are imported from the version-controlled copy as <em>one unit</em>, because
 * the career-profile documents depend on the careers. Both halves are checked and compared first, with nothing written;
 * if either has an error the import is refused and nothing changes. Every passage is embedded before a transaction
 * opens. Only then are the careers and the passages written in one transaction, and after it commits the recommender is
 * given the new careers.
 *
 * <p>Only the repository's own copy is ever read: nothing is uploaded, typed or chosen. One import runs at a time.
 * Logs carry versions, counts and record identifiers, never a field's text.
 */
public class DatasetImportService {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportService.class);

    private final Path datasetsDir;
    private final JsonMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final CareersImporter careers;
    private final KnowledgeBaseImporter knowledge;
    private final CareerRanking ranking;
    private final ReentrantLock running = new ReentrantLock();

    public DatasetImportService(Path datasetsDir, JsonMapper json, JdbcTemplate jdbc, TransactionTemplate tx,
            CareersImporter careers, KnowledgeBaseImporter knowledge, CareerRanking ranking) {
        this.datasetsDir = datasetsDir;
        this.json = json;
        this.jdbc = jdbc;
        this.tx = tx;
        this.careers = careers;
        this.knowledge = knowledge;
        this.ranking = ranking;
    }

    /** What is loaded now, and the versions the repository copy holds. */
    public DatasetStatus status() {
        JsonNode rules;
        try {
            rules = json.readTree(Files.readString(datasetsDir.resolve("curation-rules.json")));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the rule file in " + datasetsDir, e);
        }
        List<String> versions = jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class);
        Integer active = jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'active'", Integer.class);
        Integer retired = jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'retired'", Integer.class);
        return new DatasetStatus(
                new DatasetStatus.Careers(versions.size() == 1 ? versions.get(0) : null, active == null ? 0 : active,
                        retired == null ? 0 : retired, rules.required("dataset_version").asString()),
                new DatasetStatus.KnowledgeBase(knowledge.loadedVersion(), knowledge.loadedDocuments(),
                        knowledge.loadedPassages(),
                        rules.required("knowledge_base").required("kb_version").asString()));
    }

    /** Imports the deployed copy, {@code datasets/}. */
    public DatasetReport importCopy() {
        return importFrom(datasetsDir);
    }

    /**
     * Imports the copy in {@code copyDir}; the tests point it at altered copies.
     *
     * @throws CareersImporter.ImportRunningException another import is running; nothing was changed
     * @throws DatasetImportUnavailableException the model server could not embed the passages; nothing was changed
     */
    public DatasetReport importFrom(Path copyDir) {
        if (!running.tryLock()) {
            throw new CareersImporter.ImportRunningException();
        }
        try {
            DatasetReport report = run(copyDir);
            log.info("Dataset import {}: careers {} -> {} ({} active, {} retired), knowledge base {} -> {} "
                    + "({} documents, {} passages), {} error(s), {} warning(s), recommender refreshed: {}",
                    report.outcome(), report.careers().versionBefore(), report.careers().versionAfter(),
                    report.careers().active(), report.careers().retired(), report.knowledgeBase().versionBefore(),
                    report.knowledgeBase().versionAfter(), report.knowledgeBase().documents(),
                    report.knowledgeBase().passages(), report.errors().size(), report.warnings().size(),
                    report.recommenderRefreshed());
            return report;
        } finally {
            running.unlock();
        }
    }

    private DatasetReport run(Path copyDir) {
        CareersImporter.Plan careersPlan;
        KnowledgeBaseImporter.Plan knowledgePlan;
        try {
            careersPlan = careers.plan(copyDir);
            knowledgePlan = knowledge.plan(copyDir);
        } catch (UncheckedIOException | JacksonException | IllegalStateException | IllegalArgumentException e) {
            // No rule file, invalid JSON, a section the importers need that is not there: the copy cannot be judged,
            // which is a refusal the administrator can read, not a fault of the platform.
            return unreadable(e);
        }

        List<DatasetReport.Problem> errors = new ArrayList<>();
        careersPlan.errors().forEach(p -> errors.add(new DatasetReport.Problem("careers", p.record(), p.field(), p.message())));
        knowledgePlan.errors().forEach(p -> errors.add(new DatasetReport.Problem("knowledgeBase", p.record(), p.field(), p.message())));
        List<DatasetReport.Problem> warnings = careersPlan.warnings().stream()
                .map(p -> new DatasetReport.Problem("careers", p.record(), p.field(), p.message())).toList();

        boolean careersChange = careersPlan.outcome() == CareersImporter.Outcome.APPLIED;
        boolean knowledgeChange = knowledgePlan.changed();
        if (!errors.isEmpty()) {
            return report(DatasetReport.Outcome.REFUSED, careersPlan, knowledgePlan, errors, warnings, null);
        }
        if (!careersChange && !knowledgeChange) {
            return report(DatasetReport.Outcome.NO_CHANGE, careersPlan, knowledgePlan, errors, warnings, null);
        }

        // Every embedding is computed before the transaction opens: a model failure leaves everything as it was.
        KnowledgeBaseImporter.Plan embedded;
        try {
            embedded = knowledge.embed(knowledgePlan);
        } catch (ModelUnavailableException e) {
            throw new DatasetImportUnavailableException(e);
        }
        tx.executeWithoutResult(status -> {
            careers.apply(careersPlan);
            knowledge.apply(embedded);
        });

        Boolean refreshed = null;
        if (careersChange) {
            try {
                ranking.refresh();
                refreshed = true;
            } catch (RuntimeException e) {
                // The import stands. The next recommendation request finds the recommender stale and refreshes it.
                log.warn("Recommender not refreshed after the import: {}", e.getMessage());
                refreshed = false;
            }
        }
        return report(DatasetReport.Outcome.APPLIED, careersPlan, embedded, errors, warnings, refreshed);
    }

    /** A copy that cannot be read: refused with the reason, everything as it was. The message names a file, never a value. */
    private DatasetReport unreadable(RuntimeException cause) {
        DatasetStatus now = status();
        String reason = cause.getClass().getSimpleName() + (cause.getMessage() == null ? "" : ": " + firstLine(cause.getMessage()));
        return new DatasetReport(DatasetReport.Outcome.REFUSED,
                new DatasetReport.Careers(now.careers().loadedVersion(), now.careers().loadedVersion(),
                        now.careers().active(), now.careers().retired(), List.of(), java.util.Map.of(), List.of()),
                new DatasetReport.KnowledgeBase(now.knowledgeBase().loadedVersion(), now.knowledgeBase().loadedVersion(),
                        now.knowledgeBase().documents(), now.knowledgeBase().passages(), List.of(), List.of(), List.of()),
                List.of(new DatasetReport.Problem("copy", "curation-rules.json", "",
                        "the copy cannot be read as a dataset (" + reason + ")")),
                List.of(), null);
    }

    private static String firstLine(String text) {
        int end = text.indexOf('\n');
        String line = end < 0 ? text : text.substring(0, end);
        return line.length() > 200 ? line.substring(0, 200) + "…" : line;
    }

    private DatasetReport report(DatasetReport.Outcome outcome, CareersImporter.Plan careersPlan,
            KnowledgeBaseImporter.Plan knowledgePlan, List<DatasetReport.Problem> errors,
            List<DatasetReport.Problem> warnings, Boolean refreshed) {
        CareersImporter.Result c = careers.resultOf(careersPlan);
        boolean applied = outcome == DatasetReport.Outcome.APPLIED;
        // A refused import changed nothing, even if the careers half alone would have applied.
        return new DatasetReport(outcome,
                new DatasetReport.Careers(c.versionBefore(), applied ? c.versionAfter() : c.versionBefore(), c.active(),
                        c.retired(), applied ? c.added() : List.of(), applied ? c.updated() : java.util.Map.of(),
                        applied ? c.retiredNow() : List.of()),
                new DatasetReport.KnowledgeBase(knowledgePlan.versionBefore(),
                        applied ? knowledgePlan.versionAfter() : knowledgePlan.versionBefore(),
                        knowledge.loadedDocuments(), knowledge.loadedPassages(),
                        applied ? knowledgePlan.documentsAdded() : List.of(),
                        applied ? knowledgePlan.documentsRemoved() : List.of(),
                        applied ? knowledgePlan.documentsChanged() : List.of()),
                List.copyOf(errors), List.copyOf(warnings), refreshed);
    }
}
