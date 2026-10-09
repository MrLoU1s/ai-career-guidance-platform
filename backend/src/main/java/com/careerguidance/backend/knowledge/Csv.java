package com.careerguidance.backend.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the curated CSV registers (RFC 4180: comma-separated, fields optionally double-quoted, a quote
 * inside a quoted field doubled) into one map per row, keyed by the header, as Python's
 * {@code csv.DictReader} does for the curation tools. Small enough not to justify a dependency.
 */
public final class Csv {

    private Csv() {
    }

    public static List<Map<String, String>> read(String content) {
        List<List<String>> records = parse(content.startsWith("﻿") ? content.substring(1) : content);
        if (records.isEmpty()) {
            throw new IllegalArgumentException("a CSV register has no header row");
        }
        List<String> header = records.get(0);
        List<Map<String, String>> rows = new ArrayList<>();
        for (int r = 1; r < records.size(); r++) {
            List<String> fields = records.get(r);
            if (fields.size() == 1 && fields.get(0).isEmpty()) {
                continue; // a blank line, which DictReader also skips
            }
            if (fields.size() != header.size()) {
                throw new IllegalArgumentException("CSV row " + r + " has " + fields.size() + " fields; the header has "
                        + header.size());
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 0; c < header.size(); c++) {
                row.put(header.get(c), fields.get(c));
            }
            rows.add(row);
        }
        return rows;
    }

    /** Raw records, header included, with no field-count check: for a file whose trailing free-text column has stray commas. */
    public static List<List<String>> records(String content) {
        return parse(content.startsWith("﻿") ? content.substring(1) : content);
    }

    private static List<List<String>> parse(String s) {
        List<List<String>> records = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < s.length() && s.charAt(i + 1) == '"') {
                    field.append('"');
                    i += 2;
                    continue;
                }
                if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                fields.add(field.toString());
                field.setLength(0);
                records.add(fields);
                fields = new ArrayList<>();
                if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                    i++;
                }
            } else {
                field.append(c);
            }
            i++;
        }
        if (quoted) {
            throw new IllegalArgumentException("a CSV register ends inside a quoted field");
        }
        if (field.length() > 0 || !fields.isEmpty()) {
            fields.add(field.toString());
            records.add(fields);
        }
        return records;
    }
}
