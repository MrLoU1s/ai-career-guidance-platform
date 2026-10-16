package com.careerguidance.backend.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The knowledge base's document register ({@code documents.csv}), read once at startup: the titles the
 * "Retrieved from:" line names (G-e point 8). A title comes from the register rather than from the stored
 * passage, so it is still shown for an answer whose document has since been removed from the index.
 */
public final class DocumentRegister {

    private final Map<String, String> titles;
    private final Map<String, String> categories;

    DocumentRegister(Map<String, String> titles, Map<String, String> categories) {
        this.titles = Map.copyOf(titles);
        this.categories = Map.copyOf(categories);
    }

    public static DocumentRegister load(Path datasetsDir) {
        try {
            Map<String, String> titles = new LinkedHashMap<>();
            Map<String, String> categories = new LinkedHashMap<>();
            for (Map<String, String> row : Csv.read(Files.readString(datasetsDir.resolve("knowledge-base/documents.csv")))) {
                titles.put(row.get("document_id"), row.get("title"));
                categories.put(row.get("document_id"), row.get("category"));
            }
            return new DocumentRegister(titles, categories);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the knowledge-base register under " + datasetsDir, e);
        }
    }

    /** The document's category ({@code cv-preparation}, {@code career-profile} and so on), or null if not listed. */
    public String category(String documentId) {
        return categories.get(documentId);
    }

    /** The document's title, or its identifier if the register no longer lists it. */
    public String title(String documentId) {
        return titles.getOrDefault(documentId, documentId);
    }
}
