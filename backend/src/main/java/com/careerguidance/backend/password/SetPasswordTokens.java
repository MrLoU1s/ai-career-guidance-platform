package com.careerguidance.backend.password;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * FR-11 rule 3: a token is 32 bytes from a cryptographically secure generator, sent as base64url, and
 * stored only as its SHA-256. A database leak therefore yields no usable link, and the raw token exists
 * only in the message that carries it.
 */
public final class SetPasswordTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private SetPasswordTokens() {
    }

    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Lower-case hex SHA-256, the form stored in {@code password_tokens.token_hash}. */
    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", ex);
        }
    }
}
