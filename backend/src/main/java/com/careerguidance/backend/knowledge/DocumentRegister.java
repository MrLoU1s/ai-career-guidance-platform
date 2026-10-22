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
    private final Map<String, String> origins;

    DocumentRegister(Map<String, String> titles, Map<String, String> categories) {
        this(titles, categories, Map.of());
    }

    DocumentRegister(Map<String, String> titles, Map<String, String> categories, Map<String, String> origins) {
        this.titles = Map.copyOf(titles);
        this.categories = Map.copyOf(categories);
        this.origins = Map.copyOf(origins);
    }

    public static DocumentRegister load(Path datasetsDir) {
        try {
            Map<String, String> titles = new LinkedHashMap<>();
            Map<String, String> categories = new LinkedHashMap<>();
            Map<String, String> origins = new LinkedHashMap<>();
            for (Map<String, String> row : Csv.read(Files.readString(datasetsDir.resolve("knowledge-base/documents.csv")))) {
                titles.put(row.get("document_id"), row.get("title"));
                categories.put(row.get("document_id"), row.get("category"));
                if (row.get("origin") != null && !row.get("origin").isBlank()) {
                    origins.put(row.get("document_id"), row.get("origin").strip());
                }
            }
            return new DocumentRegister(titles, categories, origins);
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

    /**
     * Where the document's guidance comes from ({@code uk}, {@code international}, {@code kenya}, {@code dataset} or, for the
     * platform guide, {@code platform}), or null.
     */
    public String origin(String documentId) {
        return origins.get(documentId);
    }

    /**
     * The words a passage's heading carries in the prompt (Decision 69(e)): the words of prompt rule 4, so the model can name
     * where international guidance comes from. A passage of the platform guide is labelled as being about this platform, so
     * the model never takes it for career guidance (Decision 81(d)). Nothing for a generated document, whose origin is the
     * platform's own data, and nothing for a document the register does not give an origin.
     */
    public String originLabel(String documentId) {
        return switch (origin(documentId) == null ? "" : origin(documentId)) {
            case "uk" -> "UK guidance";
            case "international" -> "international guidance";
            case "kenya" -> "Kenyan source";
            case "platform" -> "about this platform";
            default -> null;
        };
    }
}
