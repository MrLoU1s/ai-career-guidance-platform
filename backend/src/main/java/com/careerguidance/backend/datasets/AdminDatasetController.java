package com.careerguidance.backend.datasets;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * FR-07 / FR-08 for the administrator (UC-07, UC-08; Decision 54; specification Part 2 and AS4): what is loaded and
 * what the repository copy holds, and one operation that loads the copy. Administrator only: a student or an
 * anonymous caller is refused before anything runs (NFR-05).
 *
 * <p>There is no endpoint to add, edit or delete a record or a document, to upload a file, to choose a version or to
 * read an earlier import: data changes only by importing the version-controlled files (G-d; Decision 54(b)).
 */
@RestController
@RequestMapping("/api/admin/datasets")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class AdminDatasetController {

    private final DatasetImportService datasets;
    private final com.careerguidance.backend.account.AdminAudit audit;

    public AdminDatasetController(DatasetImportService datasets, com.careerguidance.backend.account.AdminAudit audit) {
        this.datasets = datasets;
        this.audit = audit;
    }

    @GetMapping
    public DatasetStatus status() {
        return datasets.status();
    }

    /**
     * Imports the repository copy. The answer is always a report: applied, nothing to change, or refused with every
     * finding (a refusal is the result the administrator asked to see, not a failure of the request). A second import
     * while one runs gets 409, and a model server that cannot embed the passages gets 503; neither changed anything.
     */
    @PostMapping("/import")
    public DatasetReport importCopy() {
        DatasetReport report = datasets.importCopy();
        audit.record(com.careerguidance.backend.account.AdminAudit.IMPORT_DATASETS, null, null, null, report.outcome().name());
        return report;
    }
}
