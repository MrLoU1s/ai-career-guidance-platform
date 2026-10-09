package com.careerguidance.backend.datasets;

/**
 * What is loaded and what the repository copy holds (Decision 54(a): "the current dataset and knowledge-base versions
 * and counts"; specification AS4). The repository version is read from the mounted copy's rule file each time, so a
 * copy updated on the server shows at once; seeing it beside the loaded version is how a refused start-up import
 * becomes visible. A version is null when nothing is loaded.
 */
public record DatasetStatus(Careers careers, KnowledgeBase knowledgeBase) {

    public record Careers(String loadedVersion, int active, int retired, String repositoryVersion) {
    }

    public record KnowledgeBase(String loadedVersion, int documents, int passages, String repositoryVersion) {
    }
}
