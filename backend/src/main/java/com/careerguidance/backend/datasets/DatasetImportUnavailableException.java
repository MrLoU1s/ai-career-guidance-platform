package com.careerguidance.backend.datasets;

/**
 * The model server could not embed the knowledge base's passages, so the import could not be prepared. Nothing was
 * changed: every passage is embedded before any write begins.
 */
public class DatasetImportUnavailableException extends RuntimeException {

    public static final String MESSAGE =
            "The model server is not available, so the knowledge base could not be embedded. Nothing was changed.";

    public DatasetImportUnavailableException(Throwable cause) {
        super(MESSAGE, cause);
    }
}
