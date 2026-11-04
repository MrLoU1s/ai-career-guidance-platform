package com.careerguidance.backend.cvcoaching;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * "How screening software may read this file" (v2 plan 6.18; Decision 100(f); Decision 106). By rule, with no model, from the file
 * itself while it is held in memory at the start of a run, and from the text extracted from it:
 * <ul>
 * <li>the text in the order the platform's own reader takes it from the file;</li>
 * <li>findings, each with a fix and the knowledge-base guidance it comes from: text set side by side (columns, or a table in a PDF),
 * tables and text boxes in a Word file, contact details only in a Word file's header or footer, no recognised section headings, and
 * dates in forms software may not read as dates.</li>
 * </ul>
 * No score, count or verdict, and no claim about any particular employer's system: a finding says what the file does and what the
 * cited guidance advises. Nothing here logs the file or its text. The file is never stored: only this part is.
 */
public final class ScreeningRead {

    /** The knowledge-base documents the findings cite (datasets/knowledge-base; Decision 106). */
    static final String GUIDANCE = "cv-screening-software";
    static final String GUIDANCE_TITLE = "How screening software may read a CV file";
    static final String KENYAN = "cv-screening-software-kenya";
    static final String KENYAN_TITLE = "How screening software may read a CV: advice from a Kenyan careers platform";

    private static final int QUOTE_CHARS = 80;
    private static final int MAX_QUOTES = 3;
    /** Lines of the extracted text shown in reading order; a CV is at most 3,000 words, so this keeps all of a real one. */
    static final int MAX_ORDER_LINES = 400;

    // a side-by-side layout in a PDF: rows whose second block of text starts at one shared place across the page (curation
    // parameters, chosen on made-up files; not findings)
    private static final float SAME_ROW = 2.5f;
    private static final float GAP = 18f;
    private static final float SAME_START = 4f;
    private static final int MIN_ROWS = 5;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w.])\\+?\\d[\\d\\s().\\-]{6,}\\d(?![\\w])");

    private static final String MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?"
            + "|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?";
    /** "Jan '19", "’21": a year cut to two figures behind an apostrophe. */
    private static final Pattern APOSTROPHE_YEAR = Pattern.compile("(?<![\\p{L}\\d])['‘’]\\d{2}(?!\\d)");
    /** "2019-21", "2019/20": a range whose second year is cut to two figures. */
    private static final Pattern SHORT_RANGE = Pattern.compile("(?<!\\d)(?:19|20)\\d{2}\\s*[-–—/]\\s*\\d{2}(?![\\d/.])");
    /** "Summer 2021": a season, which is no month. */
    private static final Pattern SEASON = Pattern.compile("(?i)\\b(?:spring|summer|autumn|fall|winter)\\s+(?:of\\s+)?(?:19|20)\\d{2}\\b");
    /** "12/03/2021": a day in figures, which may be read month first or day first. */
    private static final Pattern DAY_DATE = Pattern.compile("(?<![\\d/.])\\d{1,2}[/.\\-]\\d{1,2}[/.\\-](?:19|20)?\\d{2}(?![\\d/.])");
    private static final Pattern DATE_TOKEN = Pattern.compile("(?i)^(?:" + MONTHS + ")\\.?$|^\\d{1,4}$|^(?:present|current|now|to|date"
            + "|ongoing|till|until)$|^[-–—/.|·]+$");

    private ScreeningRead() {
    }

    /** One finding: what the file does, the lines that show it, the fix, and the guidance it comes from. */
    record Finding(String kind, String finding, List<String> quotes, String fix, List<Map<String, String>> sources) {

        Map<String, Object> view() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("finding", finding);
            m.put("quotes", quotes);
            m.put("fix", fix);
            m.put("sources", sources);
            return m;
        }
    }

    /**
     * The part as stored: {@code order} (the extracted lines, in order), {@code findings}, and {@code file} ("pdf" or "docx").
     *
     * @param file the CV file, as uploaded; its type was already decided by its first bytes ({@link CvText})
     * @param text the text {@link CvText} extracted from it
     */
    public static Map<String, Object> read(byte[] file, String text, long maxExpandedBytes) {
        List<Finding> findings = new ArrayList<>();
        boolean pdf = file.length >= 5 && new String(file, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-");
        if (pdf) {
            sideBySide(file).ifPresent(findings::add);
        } else {
            findings.addAll(word(DocxText.parts(file, maxExpandedBytes)));
        }
        headings(text).ifPresent(findings::add);
        dates(text).ifPresent(findings::add);

        List<String> order = Arrays.stream(text.split("\n")).limit(MAX_ORDER_LINES).toList();
        Map<String, Object> part = new LinkedHashMap<>();
        part.put("file", pdf ? "pdf" : "docx");
        part.put("order", order);
        part.put("findings", findings.stream().map(Finding::view).toList());
        return part;
    }

    // ---- a PDF: text set side by side ----------------------------------------------------------------------------------------

    private record Word(int page, float x0, float x1, float y, float height, String text) {
    }

    /** Every word of the PDF with where it sits; PDFBox reads the file from memory, as {@link PdfText} does. */
    private static final class Positions extends PDFTextStripper {

        final List<Word> words = new ArrayList<>();
        final Map<Integer, float[]> sizes = new LinkedHashMap<>();
        private int page;

        @Override
        protected void startPage(PDPage p) throws IOException {
            page++;
            sizes.put(page, new float[] {p.getMediaBox().getWidth(), p.getMediaBox().getHeight()});
            super.startPage(p);
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            if (positions.isEmpty() || text.isBlank()) {
                return;
            }
            // a "string" here is one word or a run of words: split it again where the glyphs leave a gap
            List<TextPosition> run = new ArrayList<>();
            for (TextPosition t : positions) {
                if (t.getUnicode() == null || t.getUnicode().isBlank()) {
                    flush(run);
                    continue;
                }
                if (!run.isEmpty()) {
                    TextPosition last = run.get(run.size() - 1);
                    if (t.getXDirAdj() - (last.getXDirAdj() + last.getWidthDirAdj()) > GAP / 2) {
                        flush(run);
                    }
                }
                run.add(t);
            }
            flush(run);
        }

        private void flush(List<TextPosition> run) {
            if (run.isEmpty()) {
                return;
            }
            StringBuilder s = new StringBuilder();
            run.forEach(t -> s.append(t.getUnicode()));
            TextPosition first = run.get(0);
            TextPosition last = run.get(run.size() - 1);
            words.add(new Word(page, first.getXDirAdj(), last.getXDirAdj() + last.getWidthDirAdj(), first.getYDirAdj(),
                    first.getHeightDir(), s.toString()));
            run.clear();
        }
    }

    static java.util.Optional<Finding> sideBySide(byte[] file) {
        Positions reader = new Positions();
        try (PDDocument document = Loader.loadPDF(file, "", null, null, IOUtils.createMemoryOnlyStreamCache())) {
            reader.setSortByPosition(false);
            reader.getText(document);
        } catch (IOException | RuntimeException e) {
            return java.util.Optional.empty(); // the text was already read; a layout that cannot be measured has no finding
        }
        for (Map.Entry<Integer, float[]> size : reader.sizes.entrySet()) {
            int page = size.getKey();
            float width = size.getValue()[0];
            float height = size.getValue()[1];
            List<Word> words = reader.words.stream().filter(w -> w.page() == page)
                    .sorted(Comparator.comparingDouble(Word::y).thenComparingDouble(Word::x0)).toList();
            // rows: words on one line across the whole page, whatever order the file drew them in
            List<List<Word>> rows = new ArrayList<>();
            for (Word w : words) {
                List<Word> row = rows.isEmpty() ? null : rows.get(rows.size() - 1);
                if (row != null && Math.abs(row.get(0).y() - w.y()) <= Math.max(SAME_ROW, row.get(0).height() / 2)) {
                    row.add(w);
                } else {
                    rows.add(new ArrayList<>(List.of(w)));
                }
            }
            // in each row, the blocks after a wide gap that are not only a date, and where each starts
            List<float[]> starts = new ArrayList<>(); // x, y
            List<String> texts = new ArrayList<>();
            for (List<Word> row : rows) {
                row.sort(Comparator.comparingDouble(Word::x0));
                List<List<Word>> blocks = new ArrayList<>();
                for (Word w : row) {
                    List<Word> block = blocks.isEmpty() ? null : blocks.get(blocks.size() - 1);
                    if (block != null && w.x0() - block.get(block.size() - 1).x1() <= GAP) {
                        block.add(w);
                    } else {
                        blocks.add(new ArrayList<>(List.of(w)));
                    }
                }
                for (int b = 1; b < blocks.size(); b++) {
                    List<Word> block = blocks.get(b);
                    if (block.stream().allMatch(w -> DATE_TOKEN.matcher(w.text().replaceAll("[,;:()]", "")).matches())) {
                        continue; // a date set to the right of a job's line is no column
                    }
                    starts.add(new float[] {block.get(0).x0(), block.get(0).y()});
                    texts.add(String.join(" ", block.stream().map(Word::text).toList()));
                }
            }
            // the place most of those blocks start at, and whether enough rows down the page share it
            for (float[] candidate : starts) {
                float x = candidate[0];
                if (x < width * 0.2f || x > width * 0.8f) {
                    continue;
                }
                List<Integer> same = new ArrayList<>();
                for (int i = 0; i < starts.size(); i++) {
                    if (Math.abs(starts.get(i)[0] - x) <= SAME_START) {
                        same.add(i);
                    }
                }
                if (same.size() < MIN_ROWS) {
                    continue;
                }
                double top = same.stream().mapToDouble(i -> starts.get(i)[1]).min().orElse(0);
                double bottom = same.stream().mapToDouble(i -> starts.get(i)[1]).max().orElse(0);
                if (bottom - top < height * 0.15) {
                    continue;
                }
                List<String> quotes = same.stream().map(texts::get).map(ScreeningRead::quote).distinct().limit(2).toList();
                return java.util.Optional.of(new Finding("columns",
                        "Parts of this file sit side by side, as columns or a table: for example, the text beginning with the lines "
                                + "below sits beside other text. Software that reads straight across the page can mix the two sides "
                                + "together, so that a skill ends up in the middle of a job's lines.",
                        quotes, "Put everything in one column, read from top to bottom, with each section under its own heading.",
                        List.of(source(GUIDANCE, GUIDANCE_TITLE, "Layout the software may misread"),
                                source(KENYAN, KENYAN_TITLE, "What it may misread"))));
            }
        }
        return java.util.Optional.empty();
    }

    // ---- a Word file: columns, tables, text boxes, the header -----------------------------------------------------------------

    private static final String W = DocxText.W;

    static List<Finding> word(DocxText.Parts parts) {
        List<Finding> out = new ArrayList<>();
        Layout layout = layoutOf(parts.body());
        if (layout.columns) {
            out.add(new Finding("columns", "This document is set out in more than one column. Software that reads straight across "
                    + "the page can mix the columns together, so that a skill ends up in the middle of a job's lines.", List.of(),
                    "Put everything in one column, read from top to bottom, with each section under its own heading.",
                    List.of(source(GUIDANCE, GUIDANCE_TITLE, "Layout the software may misread"),
                            source(KENYAN, KENYAN_TITLE, "What it may misread"))));
        }
        if (layout.tableRow != null) {
            out.add(new Finding("tables", "This document holds a table, for example the row below. Software often skips what is "
                    + "inside a table, or reads its cells in an order you did not mean.", List.of(quote(layout.tableRow)),
                    "Write the same content as ordinary lines under a heading, one item to a line.",
                    List.of(source(GUIDANCE, GUIDANCE_TITLE, "Layout the software may misread"),
                            source(KENYAN, KENYAN_TITLE, "What it may misread"))));
        }
        if (layout.textBox != null) {
            out.add(new Finding("text boxes", "This document holds a text box, beginning with the line below. What is inside a text "
                    + "box is often skipped.", List.of(quote(layout.textBox)),
                    "Move what is in the text box into the body of the page.",
                    List.of(source(KENYAN, KENYAN_TITLE, "What it may misread"))));
        }
        StringBuilder margins = new StringBuilder();
        parts.headers().forEach(h -> margins.append(DocxText.textOf(h)).append('\n'));
        parts.footers().forEach(f -> margins.append(DocxText.textOf(f)).append('\n'));
        String body = DocxText.textOf(parts.body());
        List<String> only = new ArrayList<>();
        if (hasEmail(margins.toString()) && !hasEmail(body)) {
            only.add("email address");
        }
        if (hasPhone(margins.toString()) && !hasPhone(body)) {
            only.add("phone number");
        }
        if (!only.isEmpty()) {
            out.add(new Finding("header", "Your " + String.join(" and ", only) + " " + (only.size() == 1 ? "is" : "are")
                    + " only in the page's header or footer. Software may not read the header or the footer, so your contact "
                    + "details can be lost.", List.of(),
                    "Put your name, phone, email and town in the body of the page, at the top.",
                    List.of(source(GUIDANCE, GUIDANCE_TITLE, "Layout the software may misread"),
                            source(KENYAN, KENYAN_TITLE, "What to keep"))));
        }
        return out;
    }

    private static final class Layout {
        boolean columns;
        String tableRow;
        String textBox;
    }

    /** One pass over the body: section columns, the first table row of two cells or more, the first text box's text. */
    private static Layout layoutOf(byte[] body) {
        Layout layout = new Layout();
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        int skip = 0;
        int textBoxes = 0;
        int rowCells = 0;
        boolean inRow = false;
        boolean inText = false;
        StringBuilder cell = new StringBuilder();
        List<String> cells = new ArrayList<>();
        StringBuilder box = new StringBuilder();
        try {
            XMLStreamReader xml = factory.createXMLStreamReader(new ByteArrayInputStream(body));
            while (xml.hasNext()) {
                int event = xml.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (skip > 0 || DocxText.isFallback(xml)) {
                        skip++;
                        continue;
                    }
                    if (!W.equals(xml.getNamespaceURI())) {
                        continue;
                    }
                    switch (xml.getLocalName()) {
                        case "cols" -> {
                            String num = xml.getAttributeValue(W, "num");
                            if (num != null && num.matches("\\d+") && Integer.parseInt(num) >= 2) {
                                layout.columns = true;
                            }
                        }
                        case "tr" -> {
                            inRow = true;
                            rowCells = 0;
                            cells.clear();
                        }
                        case "tc" -> {
                            rowCells++;
                            cell.setLength(0);
                        }
                        case "txbxContent" -> textBoxes++;
                        case "t" -> inText = true;
                        default -> {
                        }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    if (skip > 0) {
                        skip--;
                        continue;
                    }
                    if (!W.equals(xml.getNamespaceURI())) {
                        continue;
                    }
                    switch (xml.getLocalName()) {
                        case "tc" -> cells.add(cell.toString().strip());
                        case "tr" -> {
                            if (inRow && rowCells >= 2 && layout.tableRow == null && cells.stream().anyMatch(c -> !c.isEmpty())) {
                                layout.tableRow = String.join(" | ", cells);
                            }
                            inRow = false;
                        }
                        case "txbxContent" -> {
                            textBoxes--;
                            if (layout.textBox == null && !box.toString().isBlank()) {
                                layout.textBox = box.toString().strip();
                            }
                            box.setLength(0);
                        }
                        case "p" -> {
                            if (textBoxes > 0 && !box.isEmpty()) {
                                box.append(' ');
                            }
                            if (inRow) {
                                cell.append(' ');
                            }
                        }
                        case "t" -> inText = false;
                        default -> {
                        }
                    }
                } else if ((event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) && inText && skip == 0) {
                    if (inRow) {
                        cell.append(xml.getText());
                    }
                    if (textBoxes > 0) {
                        box.append(xml.getText());
                    }
                }
            }
        } catch (XMLStreamException e) {
            return layout; // the text was already read; a layout that cannot be read has no finding
        }
        return layout;
    }

    private static boolean hasEmail(String text) {
        return EMAIL.matcher(text).find();
    }

    private static boolean hasPhone(String text) {
        Matcher phone = PHONE.matcher(EMAIL.matcher(text).replaceAll(" "));
        while (phone.find()) {
            if (phone.group().replaceAll("\\D", "").length() >= 9) {
                return true;
            }
        }
        return false;
    }

    // ---- headings and dates, from the text ----------------------------------------------------------------------------------

    private static final Set<String> MAIN = Set.of("Education", "Work experience", "Skills");
    private static final Pattern HEADING_LIKE = Pattern.compile("^[\\p{Lu}][\\p{L}&'’ ]{2,40}:?$");

    static java.util.Optional<Finding> headings(String text) {
        List<Map.Entry<String, String>> found = CvAnalysis.headingLines(text);
        boolean main = found.stream().anyMatch(e -> MAIN.contains(e.getKey()));
        if (main && found.size() >= 2) {
            return java.util.Optional.empty();
        }
        Set<String> recognised = new LinkedHashSet<>();
        found.forEach(e -> recognised.add(e.getValue()));
        List<String> lines = Arrays.stream(text.split("\n")).map(String::strip).toList();
        // lines that look like headings but are not standard ones: short, on their own, capitalised, no figures, after the name
        List<String> unusual = new ArrayList<>();
        for (int i = 3; i < lines.size() && unusual.size() < MAX_QUOTES; i++) {
            String line = lines.get(i);
            String[] words = line.split("\\s+");
            boolean capitalised = line.equals(line.toUpperCase(Locale.ROOT))
                    || Arrays.stream(words).allMatch(w -> w.isEmpty() || !Character.isLowerCase(w.codePointAt(0))
                            || Set.of("and", "of", "the", "my", "i", "to", "in", "&").contains(w.toLowerCase(Locale.ROOT)));
            if (words.length <= 4 && HEADING_LIKE.matcher(line).matches() && capitalised && !recognised.contains(line)
                    && !EMAIL.matcher(line).find()) {
                unusual.add(quote(line));
            }
        }
        String finding = found.isEmpty()
                ? "I could not find standard section headings, such as Education, Work experience and Skills."
                : "I found few standard section headings, and none of Education, Work experience or Skills.";
        if (main) {
            finding = "I found only one standard section heading.";
        }
        if (!unusual.isEmpty()) {
            finding += " The lines below look like headings, but software may not know what they hold.";
        }
        return java.util.Optional.of(new Finding("headings", finding, unusual,
                "Use plain, standard headings, each on its own line: for example Profile, Education, Work experience, Skills, "
                        + "Projects and Certifications.",
                List.of(source(GUIDANCE, GUIDANCE_TITLE, "Section headings"), source(KENYAN, KENYAN_TITLE, "What to keep"))));
    }

    static java.util.Optional<Finding> dates(String text) {
        List<String> odd = new ArrayList<>();
        for (String raw : text.split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || EMAIL.matcher(line).find() || hasPhone(line)) {
                continue; // a contact line's figures are no dates
            }
            if (APOSTROPHE_YEAR.matcher(line).find() || SHORT_RANGE.matcher(line).find() || SEASON.matcher(line).find()
                    || DAY_DATE.matcher(line).find()) {
                String q = quote(line);
                if (!odd.contains(q)) {
                    odd.add(q);
                }
            }
            if (odd.size() == MAX_QUOTES) {
                break;
            }
        }
        if (odd.isEmpty()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new Finding("dates", "Some dates are written in a form software may not read as a date: a year "
                + "cut to two figures, a season, or a day written in figures, as in the lines below.", odd,
                "Write each date as a month and a full year, the same way every time, such as Jan 2023 – Mar 2025.",
                List.of(source(GUIDANCE, GUIDANCE_TITLE, "Dates"), source(KENYAN, KENYAN_TITLE, "What to keep"))));
    }

    // ---- shared --------------------------------------------------------------------------------------------------------------

    private static Map<String, String> source(String documentId, String title, String section) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("documentId", documentId);
        m.put("title", title);
        m.put("section", section);
        return m;
    }

    private static String quote(String line) {
        String s = line.replaceAll("\\s+", " ").strip();
        return s.length() <= QUOTE_CHARS ? s : s.substring(0, QUOTE_CHARS).strip() + "…";
    }
}
