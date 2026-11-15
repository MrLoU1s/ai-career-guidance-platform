package com.careerguidance.backend.memory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.Locale;

/**
 * A career outside the catalogue is named by its title (Decision 149), and two writings of one title are one direction. Its key is the
 * title folded to lower case, accents dropped, every run of other characters one space; a mark on a direction (Decision 150) is stored
 * under a short digest of that key, because a topic holds forty characters and a title sixty.
 */
public final class DirectionTitle {

    private DirectionTitle() {
    }

    /** The title's key: lower case, accents dropped, every run of other characters one space, at most 80 characters. */
    public static String key(String title) {
        if (title == null) {
            return "";
        }
        String folded = Normalizer.normalize(title, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        String key = folded.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
        return key.length() > 80 ? key.substring(0, 80).strip() : key;
    }

    /** Ten hexadecimal characters standing for the title's key: stable, and no catalogue career's id has this shape. */
    public static String digest(String title) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key(title).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 5; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
