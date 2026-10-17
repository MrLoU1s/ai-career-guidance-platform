package com.careerguidance.backend;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.careerguidance.backend.knowledge.Csv;
import com.jayway.jsonpath.JsonPath;

/**
 * What the real datasets folder holds, read from it. Growth of the datasets (Decision 68) is automated and continuous, so no
 * test may hard-code a count or a version that a batch changes: it asks here instead.
 */
public final class RealDatasets {

    public static final Path DIR = Path.of("../datasets");
    public static final String DATASET_VERSION = rule("$.dataset_version");
    public static final int CAREERS = (int) rows("careers.csv").stream().filter(r -> "active".equals(r.get("status"))).count();
    public static final int DOCUMENTS = rows("knowledge-base/documents.csv").size();

    private RealDatasets() {
    }

    private static String rule(String path) {
        try {
            return JsonPath.read(Files.readString(DIR.resolve("curation-rules.json")), path);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static java.util.List<java.util.Map<String, String>> rows(String file) {
        try {
            return Csv.read(Files.readString(DIR.resolve(file)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
