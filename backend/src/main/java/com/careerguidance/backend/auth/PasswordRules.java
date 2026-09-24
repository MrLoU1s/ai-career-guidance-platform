package com.careerguidance.backend.auth;

import java.nio.charset.StandardCharsets;

/**
 * The password rules of FR-11 rule 8: 8 to 64 characters, no composition rules (NIST SP 800-63B), and
 * no more than 72 bytes in UTF-8, which is as much as bcrypt reads.
 */
public final class PasswordRules {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    public static final int MAX_BYTES = 72;

    private PasswordRules() {
    }

    public static boolean fitsHashingLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    public static boolean isAcceptable(String password) {
        int length = password.codePointCount(0, password.length());
        return length >= MIN_LENGTH && length <= MAX_LENGTH && fitsHashingLimit(password);
    }
}
