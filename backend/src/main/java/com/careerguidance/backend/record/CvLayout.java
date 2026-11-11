package com.careerguidance.backend.record;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.record.RecordEntries.Entry;

/**
 * A CV laid out by code from a version (FR-13 rule 9; v2 plan 6.18): one column, the name, one contact line, then the standard
 * headings in a fixed order, each only when it has entries. The model writes none of it: titles, organisations, dates and lines are
 * the student's own (or a rewrite the student chose for the version). The renderers ({@link CvPdf}, {@link CvDocx}) draw these blocks
 * in black Times New Roman; neither adds anything.
 */
public final class CvLayout {

    private CvLayout() {
    }

    /** What one block is, which decides only its type size and weight. */
    public enum Style {
        NAME, CONTACT, HEADING, ENTRY_TITLE, ENTRY_DATES, BULLET, PARAGRAPH
    }

    public record Block(Style style, String text) {
    }

    /**
     * What the student types at download (FR-13 rule 11): sent only to make the file, never stored, logged or sent to the model.
     *
     * @param contact the contact line's parts (phone, email, town, a link), each optional
     * @param referees each referee's lines (name, then role and organisation, then contact); empty means "Available on request."
     */
    public record Details(String name, List<String> contact, List<List<String>> referees) {
    }

    /** The headings, in the order they appear, and the kinds each holds; all are headings the platform's own CV reader knows. */
    static final List<Map.Entry<String, String>> SECTIONS = List.of(
            Map.entry("Education", "education"),
            Map.entry("Work experience", "work"),
            Map.entry("Projects", "project"),
            Map.entry("Activities", "activity"),
            Map.entry("Certifications", "certification"),
            Map.entry("Skills", "skill"));

    public static final String ON_REQUEST = "Available on request.";

    /** The blocks of a CV; {@code details} null lays it out with no name or contact line (coaching a version, FR-13 rule 13). */
    public static List<Block> blocks(CvVersions.Document document, Details details) {
        List<Block> out = new ArrayList<>();
        if (details != null) {
            out.add(new Block(Style.NAME, clean(details.name())));
            List<String> contact = details.contact() == null ? List.of()
                    : details.contact().stream().map(CvLayout::clean).filter(s -> !s.isEmpty()).toList();
            if (!contact.isEmpty()) {
                out.add(new Block(Style.CONTACT, String.join(" | ", contact)));
            }
        }
        String profile = document.version().profile();
        if (profile != null && !profile.isBlank()) {
            out.add(new Block(Style.HEADING, "Profile"));
            for (String paragraph : profile.split("\\n+")) {
                if (!paragraph.isBlank()) {
                    out.add(new Block(Style.PARAGRAPH, clean(paragraph)));
                }
            }
        }
        for (Map.Entry<String, String> section : SECTIONS) {
            List<Entry> entries = document.entries().stream().filter(e -> section.getValue().equals(e.kind())).toList();
            if (entries.isEmpty()) {
                continue;
            }
            out.add(new Block(Style.HEADING, section.getKey()));
            if ("skill".equals(section.getValue())) {
                out.add(new Block(Style.PARAGRAPH, String.join(", ", entries.stream().map(Entry::title).toList())));
                continue;
            }
            for (Entry e : entries) {
                out.add(new Block(Style.ENTRY_TITLE, titleLine(e)));
                String dates = dates(e);
                if (!dates.isEmpty()) {
                    out.add(new Block(Style.ENTRY_DATES, dates));
                }
                e.lines().forEach(line -> out.add(new Block(Style.BULLET, line)));
                if (e.link() != null) {
                    out.add(new Block(Style.BULLET, e.link()));
                }
            }
        }
        if (details != null) {
            out.add(new Block(Style.HEADING, "Referees"));
            List<List<String>> referees = details.referees() == null ? List.of() : details.referees().stream()
                    .map(r -> r == null ? List.<String>of() : r.stream().map(CvLayout::clean).filter(s -> !s.isEmpty()).toList())
                    .filter(r -> !r.isEmpty()).toList();
            if (referees.isEmpty()) {
                out.add(new Block(Style.PARAGRAPH, ON_REQUEST));
            } else {
                for (List<String> referee : referees) {
                    out.add(new Block(Style.ENTRY_TITLE, referee.get(0)));
                    referee.subList(1, referee.size()).forEach(line -> out.add(new Block(Style.ENTRY_DATES, line)));
                }
            }
        }
        return out;
    }

    /** "Title, Organisation, Location", each part only when the student gave it (FR-13 rule 9 as amended, Decision 137). */
    static String titleLine(Entry e) {
        StringBuilder line = new StringBuilder(e.title());
        if (e.organisation() != null) {
            line.append(", ").append(e.organisation());
        }
        if (e.location() != null) {
            line.append(", ").append(e.location());
        }
        return line.toString();
    }

    /** The dates as the student wrote them: "Sept 2023 – Present", or the one they gave. */
    static String dates(Entry e) {
        if (e.start() != null && e.end() != null) {
            return e.start() + " – " + e.end();
        }
        return e.start() != null ? e.start() : e.end() != null ? e.end() : "";
    }

    private static String clean(String value) {
        return RecordEntries.oneLine(value);
    }
}
