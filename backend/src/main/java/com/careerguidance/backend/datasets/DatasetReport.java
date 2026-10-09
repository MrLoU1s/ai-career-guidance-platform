package com.careerguidance.backend.datasets;

import java.util.List;
import java.util.Map;

/**
 * What an import did, for the administrator (FR-07 and FR-08 output; UC-07 and UC-08 alternate flows): the records and
 * fields affected, by identifier and name, never by value, because the curated text lives in the repository. One
 * report covers both halves, since they are applied as one unit.
 *
 * @param recommenderRefreshed true when the recommender was given the new careers, false when that failed (it is
 *        retried by the next recommendation request), and null when the careers did not change so nothing was needed
 */
public record DatasetReport(Outcome outcome, Careers careers, KnowledgeBase knowledgeBase, List<Problem> errors,
        List<Problem> warnings, Boolean recommenderRefreshed) {

    public enum Outcome { APPLIED, NO_CHANGE, REFUSED }

    /** The careers dataset: versions before and after, the counts now loaded, and what changed. */
    public record Careers(String versionBefore, String versionAfter, int active, int retired, List<String> added,
            Map<String, List<String>> updated, List<String> retiredNow) {
    }

    /** The knowledge base: versions before and after, the counts now loaded, and which documents changed. */
    public record KnowledgeBase(String versionBefore, String versionAfter, int documents, int passages,
            List<String> documentsAdded, List<String> documentsRemoved, List<String> documentsChanged) {
    }

    /** One finding: which half it is about, the record (a career, a document or a file), the field, and what is wrong. */
    public record Problem(String part, String record, String field, String message) {
    }
}
