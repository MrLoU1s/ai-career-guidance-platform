package com.careerguidance.backend.account;

/**
 * A field rejected by a rule that needs the service rather than an annotation (a configured domain
 * allowlist; bcrypt's byte limit). It is reported in the same field-level shape as Bean Validation.
 */
public class FieldRejectedException extends RuntimeException {

    private final String field;

    public FieldRejectedException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
