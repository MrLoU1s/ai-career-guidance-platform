package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

/**
 * "How screening software may read this file" (Decision 100(f); Decision 106), by rule on made-up files generated as the test runs:
 * a CV with two columns or no headings gets its findings, each with a fix and its guidance; a plain CV gets none; and there is no
 * score anywhere.
 */
class ScreeningReadTest {

    private static final long MAX = 5L * 1024 * 1024;
    private static final CvText READER = new CvText(MAX, 8, 20, 3000);

    private static final List<String> PLAIN = List.of(
            "Achieng Example",
            "Kisumu | 0700 000 000 | achieng.example@example.com",
            "PROFILE",
            "Final-year statistics student who builds reports from survey data for county teams.",
            "WORK EXPERIENCE",
            "Data Intern, Example County Office, May 2025 - August 2025",
            "- Cleaned survey data for the planning team and built weekly summary tables",
            "EDUCATION",
            "BSc Statistics, Example University, 2022 - 2026",
            "SKILLS",
            "R, SQL, Excel, report writing");

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> findings(byte[] file) {
        String text = READER.extract(file);
        return (List<Map<String, Object>>) ScreeningRead.read(file, text, MAX).get("findings");
    }

    private static List<String> kinds(byte[] file) {
        return findings(file).stream().map(f -> (String) f.get("kind")).toList();
    }

    // ---- PDF -----------------------------------------------------------------------------------------------------------------

    /** A page of lines; each line is drawn at its own x (left margin or a second column) and y. */
    private static byte[] pdf(List<Object[]> placed) {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                for (Object[] p : placed) {
                    content.beginText();
                    content.setFont(font, 10);
                    content.newLineAtOffset((float) p[0], (float) p[1]);
                    content.showText((String) p[2]);
                    content.endText();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void aTwoColumnPdfIsFoundSideBySideWithItsFixAndItsGuidance() {
        List<Object[]> placed = new ArrayList<>();
        List<String> left = List.of("WORK EXPERIENCE", "Data Intern, Example County Office", "Cleaned survey data for the planning team",
                "Built weekly summary tables in R", "EDUCATION", "BSc Statistics, Example University", "PROFILE",
                "Final-year statistics student who builds reports");
        List<String> right = List.of("SKILLS", "R and SQL for reporting", "Excel pivot tables", "Report writing for officials",
                "LANGUAGES", "English and Kiswahili", "REFEREES", "Available on request");
        // the file draws the whole left column first, then the right one, as a two-column template does
        for (int i = 0; i < left.size(); i++) {
            placed.add(new Object[] {50f, 700f - 18 * i, left.get(i)});
        }
        for (int i = 0; i < right.size(); i++) {
            placed.add(new Object[] {330f, 700f - 18 * i, right.get(i)});
        }
        placed.add(new Object[] {50f, 740f, "Achieng Example, achieng.example@example.com"});
        List<Map<String, Object>> found = findings(pdf(placed));

        Map<String, Object> columns = found.stream().filter(f -> "columns".equals(f.get("kind"))).findFirst().orElseThrow();
        assertThat((List<String>) columns.get("quotes")).isNotEmpty().allMatch(q -> right.stream().anyMatch(r -> r.startsWith(q)));
        assertThat((String) columns.get("fix")).contains("one column");
        assertThat(columns.get("sources").toString()).contains(ScreeningRead.GUIDANCE).contains(ScreeningRead.KENYAN);
    }

    @Test
    void aOneColumnPdfWithItsDatesSetToTheRightHasNoColumnFinding() {
        List<Object[]> placed = new ArrayList<>();
        for (int i = 0; i < PLAIN.size(); i++) {
            placed.add(new Object[] {50f, 740f - 16 * i, PLAIN.get(i)});
        }
        // dates right-aligned on job lines, as many one-column CVs set them: no column
        for (int i = 0; i < 6; i++) {
            placed.add(new Object[] {50f, 520f - 16 * i, "Volunteer tutor, Example School"});
            placed.add(new Object[] {470f - 3 * i, 520f - 16 * i, "Jan 2023 - Mar 2025"});
        }
        assertThat(kinds(pdf(placed))).doesNotContain("columns");
    }

    @Test
    void aPlainOneColumnCvHasNothingToLookAtAndItsTextIsShownInReadingOrder() {
        byte[] file = CvFixtures.textPdf(PLAIN);
        String text = READER.extract(file);
        Map<String, Object> part = ScreeningRead.read(file, text, MAX);
        assertThat(part.get("findings")).isEqualTo(List.of());
        assertThat(part.get("file")).isEqualTo("pdf");
        assertThat((List<String>) part.get("order")).startsWith("Achieng Example").contains("WORK EXPERIENCE");
    }

    // ---- the text: headings and dates ----------------------------------------------------------------------------------------

    @Test
    void aCvWithNoRecognisedHeadingsGetsTheFindingWithItsUnusualHeadingsQuoted() {
        List<String> lines = List.of("Achieng Example", "Kisumu | achieng.example@example.com", "Final-year statistics student.",
                "My Journey", "Data Intern, Example County Office, May 2025 - August 2025",
                "Cleaned survey data for the planning team and built weekly summary tables", "What I Bring",
                "R, SQL, Excel, report writing and presenting to officials", "Where I Studied", "BSc Statistics, 2022 - 2026");
        Map<String, Object> headings = findings(CvFixtures.textPdf(lines)).stream().filter(f -> "headings".equals(f.get("kind")))
                .findFirst().orElseThrow();
        assertThat((String) headings.get("finding")).contains("could not find standard section headings");
        assertThat((List<String>) headings.get("quotes")).contains("My Journey", "What I Bring", "Where I Studied");
        assertThat((String) headings.get("fix")).contains("Education", "Work experience", "Skills");
    }

    @Test
    void datesInOddFormsAreQuotedAndPlainOnesAreNot() {
        List<String> lines = new ArrayList<>(PLAIN);
        lines.add("Volunteer, Example Club, Summer 2024");
        lines.add("Class representative, Sept '23 - June '24");
        lines.add("Attachment, Example Bank, 2021-22");
        lines.add("Certificate awarded 12/03/2021");
        Map<String, Object> dates = findings(CvFixtures.textPdf(lines)).stream().filter(f -> "dates".equals(f.get("kind")))
                .findFirst().orElseThrow();
        assertThat((List<String>) dates.get("quotes")).hasSize(3).contains("Volunteer, Example Club, Summer 2024",
                "Class representative, Sept '23 - June '24", "Attachment, Example Bank, 2021-22");
        assertThat(kinds(CvFixtures.textPdf(PLAIN))).doesNotContain("dates");
    }

    // ---- Word ----------------------------------------------------------------------------------------------------------------

    private static String paragraphs(List<String> lines) {
        StringBuilder body = new StringBuilder();
        for (String line : lines) {
            body.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(CvFixtures.escape(line)).append("</w:t></w:r></w:p>");
        }
        return body.toString();
    }

    private static byte[] docx(String bodyXml, String headerLine) {
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        parts.put("word/document.xml", CvFixtures.document(bodyXml));
        if (headerLine != null) {
            parts.put("word/header1.xml", "<?xml version=\"1.0\"?><w:hdr xmlns:w=\"" + CvFixtures.W + "\"><w:p><w:r><w:t>"
                    + CvFixtures.escape(headerLine) + "</w:t></w:r></w:p></w:hdr>");
        }
        return CvFixtures.zip(parts);
    }

    @Test
    void aWordTableIsFoundWithItsFirstRowQuoted() {
        String table = "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Skill</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Where I used it</w:t>"
                + "</w:r></w:p></w:tc></w:tr><w:tr><w:tc><w:p><w:r><w:t>R</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Attachment"
                + "</w:t></w:r></w:p></w:tc></w:tr></w:tbl>";
        Map<String, Object> tables = findings(docx(paragraphs(PLAIN) + table, null)).stream()
                .filter(f -> "tables".equals(f.get("kind"))).findFirst().orElseThrow();
        assertThat((List<String>) tables.get("quotes")).containsExactly("Skill | Where I used it");
    }

    @Test
    void wordColumnsAndATextBoxAreFound() {
        String columns = "<w:sectPr><w:cols w:num=\"2\" w:space=\"720\"/></w:sectPr>";
        assertThat(kinds(docx(paragraphs(PLAIN) + columns, null))).contains("columns");
        String box = "<w:p><w:r><w:pict><w:txbxContent><w:p><w:r><w:t>Languages: English, Kiswahili</w:t></w:r></w:p>"
                + "</w:txbxContent></w:pict></w:r></w:p>";
        Map<String, Object> textBox = findings(docx(paragraphs(PLAIN) + box, null)).stream()
                .filter(f -> "text boxes".equals(f.get("kind"))).findFirst().orElseThrow();
        assertThat((List<String>) textBox.get("quotes")).containsExactly("Languages: English, Kiswahili");
        // one column and no section columns: none
        assertThat(kinds(docx(paragraphs(PLAIN), null))).doesNotContain("columns", "tables", "text boxes");
    }

    @Test
    void contactDetailsOnlyInTheHeaderAreFoundAndContactInTheBodyToo() {
        List<String> body = new ArrayList<>(PLAIN);
        body.remove(1); // the contact line leaves the body
        Map<String, Object> header = findings(docx(paragraphs(body), "achieng.example@example.com | 0700 000 000")).stream()
                .filter(f -> "header".equals(f.get("kind"))).findFirst().orElseThrow();
        assertThat((String) header.get("finding")).contains("email address and phone number").contains("only in the page's header");
        assertThat(header.get("quotes")).as("the contact details are not quoted back").isEqualTo(List.of());
        // the same in the header and the body: nothing is lost
        assertThat(kinds(docx(paragraphs(PLAIN), "achieng.example@example.com"))).doesNotContain("header");
    }

    @Test
    void theGuidanceEveryFindingCitesIsInTheKnowledgeBaseUnderTheSameTitle() throws IOException {
        String register = java.nio.file.Files.readString(java.nio.file.Path.of("../datasets/knowledge-base/documents.csv"));
        assertThat(register).contains(ScreeningRead.GUIDANCE + "," + ScreeningRead.GUIDANCE_TITLE + ",")
                .contains(ScreeningRead.KENYAN + "," + ScreeningRead.KENYAN_TITLE + ",");
        // the sections the findings name
        String guidance = java.nio.file.Files.readString(java.nio.file.Path.of("../datasets/knowledge-base/documents/"
                + ScreeningRead.GUIDANCE + ".md"));
        assertThat(guidance).contains("## Layout the software may misread", "## Section headings", "## Dates");
        String kenyan = java.nio.file.Files.readString(java.nio.file.Path.of("../datasets/knowledge-base/documents/"
                + ScreeningRead.KENYAN + ".md"));
        assertThat(kenyan).contains("## What it may misread", "## What to keep");
    }

    @Test
    void noFindingScoresCountsOrJudgesTheFile() {
        List<String> lines = List.of("Achieng Example", "achieng.example@example.com", "Statistics student.", "My Journey",
                "Data Intern, Summer 2024", "Cleaned survey data for the planning team and built weekly summary tables",
                "Report writing and presenting to officials of the county");
        String all = findings(CvFixtures.textPdf(lines)).toString().toLowerCase();
        assertThat(all).doesNotContain("score").doesNotContain("%").doesNotContain("rating").doesNotContain("pass")
                .doesNotContain("hire").doesNotContainPattern("\\bats\\b");
    }
}
