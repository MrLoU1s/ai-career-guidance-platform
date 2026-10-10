package com.careerguidance.backend.cvreview;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.careerguidance.backend.cvreview.CvUnreadableException.Reason;

/**
 * FR-05's reading step (UC-05: "extracts and analyses the CV's content"; Decision 58, R1). The file is a byte array
 * held for one request; its type is decided by its first bytes, never by a name or a declared type, and its text is
 * extracted in memory. Nothing here writes to disk or logs anything of the file.
 */
public final class CvText {

    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZIP = {'P', 'K', 3, 4};
    /** An OLE2 compound file: a password-protected Office file, or an old binary .doc. */
    private static final byte[] OLE2 = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1};
    /** The stream an encrypted Office file stores its key data in, as OLE2 names it (UTF-16LE). */
    private static final byte[] ENCRYPTION_INFO = "EncryptionInfo".getBytes(StandardCharsets.UTF_16LE);

    private final CvReviewProperties limits;

    public CvText(CvReviewProperties limits) {
        this.limits = limits;
    }

    /** The extracted text: lines with their inner whitespace collapsed, at most one blank line in a row. */
    public String extract(byte[] file) {
        if (file.length > limits.maxBytes().toBytes()) {
            throw new CvUnreadableException(Reason.TOO_LARGE);
        }
        String raw;
        if (startsWith(file, PDF)) {
            raw = PdfText.extract(file, limits.maxPages());
        } else if (startsWith(file, ZIP)) {
            raw = DocxText.extract(file, limits.maxBytes().toBytes());
        } else if (startsWith(file, OLE2)) {
            throw new CvUnreadableException(contains(file, ENCRYPTION_INFO) ? Reason.PASSWORD_PROTECTED : Reason.UNSUPPORTED);
        } else {
            throw new CvUnreadableException(Reason.UNSUPPORTED);
        }
        String text = normalise(raw);
        int words = words(text);
        if (words < limits.minWords()) {
            throw new CvUnreadableException(Reason.NO_TEXT);
        }
        if (words > limits.maxWords()) {
            throw new CvUnreadableException(Reason.TOO_LONG);
        }
        return text;
    }

    static String normalise(String raw) {
        List<String> lines = new ArrayList<>();
        for (String line : raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            String collapsed = line.replace(' ', ' ').replaceAll("[\\s\\p{Z}]+", " ").strip();
            if (!collapsed.isEmpty() || (!lines.isEmpty() && !lines.get(lines.size() - 1).isEmpty())) {
                lines.add(collapsed);
            }
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return String.join("\n", lines);
    }

    static int words(String text) {
        String trimmed = text.strip();
        return trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
    }

    private static boolean startsWith(byte[] file, byte[] prefix) {
        return file.length >= prefix.length && Arrays.equals(file, 0, prefix.length, prefix, 0, prefix.length);
    }

    private static boolean contains(byte[] file, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= file.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (file[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
