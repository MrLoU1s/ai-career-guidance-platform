package com.careerguidance.backend.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The knowledge base's deterministic chunker, ported from the documentation repository's
 * {@code tools/chunk_kb.py} and its {@code validate_kb.parse_document} (Decision 28, C6 point 7).
 *
 * <p>Each {@code ## } section is split into passages of {@code chunkSize} words that overlap by
 * {@code chunkOverlap} words; a passage never spans a section boundary. It must give the same
 * passages as the Python tool, because the sealed gold judgments name passages by the identifier
 * built here. The Python semantics are kept on purpose, including two that look odd: every line
 * equal to the document's last non-empty line (its attribution line) is dropped from a section, and
 * a repeated heading merges its lines into the first occurrence. Words are split the way Python's
 * {@code str.split()} splits them, which also treats no-break and other Unicode spaces as separators.
 */
public final class Chunker {

    static final String SCOPE_PREFIX = "> Scope:";

    private Chunker() {
    }

    public record Passage(String passageKey, String documentId, String section, int chunkIndex, int wordCount,
            String text) {
    }

    public static List<Passage> chunkDocument(String documentId, String text, int chunkSize, int chunkOverlap) {
        String[] lines = text.split("\n", -1);
        List<String> headings = new ArrayList<>();
        Map<String, List<String>> sections = new LinkedHashMap<>();
        String title = null;
        String current = null;
        for (String line : lines) {
            if (line.startsWith("## ")) {
                current = pythonStrip(line.substring(3));
                headings.add(current);
                sections.putIfAbsent(current, new ArrayList<>());
                continue;
            }
            if (line.startsWith("# ") && title == null) {
                title = pythonStrip(line.substring(2));
                continue;
            }
            if (line.startsWith(SCOPE_PREFIX)) {
                continue;
            }
            if (current != null) {
                sections.get(current).add(line);
            }
        }
        String lastLine = "";
        for (String line : lines) {
            if (!pythonStrip(line).isEmpty()) {
                lastLine = line;
            }
        }

        List<Passage> passages = new ArrayList<>();
        for (String heading : headings) {
            List<String> body = new ArrayList<>();
            for (String line : sections.get(heading)) {
                if (!line.equals(lastLine)) {
                    body.add(line);
                }
            }
            List<String> words = pythonSplit(String.join("\n", body));
            String slug = slugify(heading);
            List<List<String>> chunks = chunkWords(words, chunkSize, chunkOverlap);
            for (int index = 0; index < chunks.size(); index++) {
                List<String> chunk = chunks.get(index);
                passages.add(new Passage(documentId + "#" + slug + "#" + index, documentId, heading, index,
                        chunk.size(), String.join(" ", chunk)));
            }
        }
        return passages;
    }

    /** Fixed-size sliding window with fixed overlap. A section no longer than {@code size} is one chunk. */
    static List<List<String>> chunkWords(List<String> words, int size, int overlap) {
        List<List<String>> chunks = new ArrayList<>();
        if (words.isEmpty()) {
            return chunks;
        }
        if (words.size() <= size) {
            chunks.add(words);
            return chunks;
        }
        int step = size - overlap;
        if (step <= 0) {
            throw new IllegalArgumentException("chunk overlap must be smaller than chunk size");
        }
        int i = 0;
        while (i < words.size()) {
            chunks.add(words.subList(i, Math.min(i + size, words.size())));
            if (i + size >= words.size()) {
                break;
            }
            i += step;
        }
        return chunks;
    }

    /** {@code re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-") or "section"}. */
    static String slugify(String text) {
        String slug = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return slug.isEmpty() ? "section" : slug;
    }

    /** Python's {@code str.split()} with no argument: runs of whitespace separate, none are kept. */
    static List<String> pythonSplit(String text) {
        List<String> words = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < text.length(); i++) {
            if (isPythonSpace(text.charAt(i))) {
                if (start >= 0) {
                    words.add(text.substring(start, i));
                    start = -1;
                }
            } else if (start < 0) {
                start = i;
            }
        }
        if (start >= 0) {
            words.add(text.substring(start));
        }
        return words;
    }

    static String pythonStrip(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isPythonSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isPythonSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    /**
     * The characters Python's {@code str.isspace()} accepts. Java's {@link Character#isWhitespace} differs:
     * it excludes the no-break spaces U+00A0, U+2007 and U+202F, and it does not include U+0085.
     */
    static boolean isPythonSpace(char c) {
        return switch (c) {
            case '\t', '\n', '\u000b', '\f', '\r', '\u001c', '\u001d', '\u001e', '\u001f', ' ', '\u0085', ' ',
                    ' ', ' ', ' ', ' ', ' ', '　' -> true;
            default -> c >= ' ' && c <= ' ';
        };
    }
}
