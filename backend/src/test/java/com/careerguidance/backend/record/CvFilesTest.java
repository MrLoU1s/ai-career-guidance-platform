package com.careerguidance.backend.record;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.junit.jupiter.api.Test;

import com.careerguidance.backend.cvcoaching.CvAnalysis;
import com.careerguidance.backend.cvcoaching.CvText;
import com.careerguidance.backend.cvcoaching.ScreeningRead;
import com.careerguidance.backend.record.RecordEntries.Entry;

/**
 * FR-13 rule 9 and acceptance test 7: a CV laid out from the record, as PDF and as Word, reads back in Times New Roman and one column,
 * and through the platform's own CV reader, which finds the standard headings and nothing screening software would read out of order.
 * The details typed at download are in the file; a layout with none (coaching a version) has no name line.
 */
class CvFilesTest {

    private static final long MAX = 5L * 1024 * 1024;
    private static final CvText READER = new CvText(MAX, 8, 20, 3000);
    private static final Instant AT = Instant.parse("2026-11-04T10:00:00Z");

    static CvVersions.Document document() {
        List<Entry> entries = List.of(
                new Entry(1, "education", "BSc Statistics", "Strathmore University", "Sept 2023", "2027",
                        List.of("Modules: Regression analysis, Survey sampling"), null, null, "form", null, AT, AT),
                new Entry(2, "work", "Data intern", "Kenya National Bureau of Statistics", "May 2025", "Aug 2025",
                        List.of("Cleaned household survey data for 1,200 respondents in R", "Wrote weekly summaries for the team lead"),
                        null, null, "cv", null, AT, AT),
                new Entry(3, "project", "County budget absorption dashboard", null, null, null,
                        List.of("Built a Power BI dashboard of budget absorption across 47 counties from 2023 to 2025"), null,
                        "suggested", "coaching", "Power BI dashboards", AT, AT),
                new Entry(4, "activity", "Treasurer", "Strathmore Statistics Society", "2024", "Present",
                        List.of("Kept the society's accounts for 80 members"), null, null, "form", null, AT, AT),
                new Entry(5, "certification", "Google Data Analytics Certificate", "Coursera", null, "2025", List.of(), null, null,
                        "form", null, AT, AT),
                new Entry(6, "skill", "R", null, null, null, List.of(), null, null, "form", null, AT, AT),
                new Entry(7, "skill", "SQL", null, null, null, List.of(), null, null, "form", null, AT, AT),
                new Entry(8, "skill", "Power BI", null, null, null, List.of(), null, null, "form", null, AT, AT));
        CvVersions.Version version = new CvVersions.Version(1, "Treasury trainee", null, null,
                "Third-year statistics student who turns public data into reports officials can act on.",
                entries.stream().map(Entry::id).toList(), Map.of(), AT, AT);
        return new CvVersions.Document(version, entries);
    }

    static final CvLayout.Details DETAILS = new CvLayout.Details("Amina Otieno",
            List.of("+254 712 345 678", "amina.otieno@example.com", "Nairobi"), List.of());

    @Test
    void thePdfIsTimesNewRomanInOneColumnAndReadsBackThroughThePlatformsOwnReader() throws Exception {
        byte[] pdf = CvPdf.render(CvLayout.blocks(document(), DETAILS));

        List<String> fonts = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (PDPage page : doc.getPages()) {
                PDResources resources = page.getResources();
                for (COSName name : resources.getFontNames()) {
                    fonts.add(resources.getFont(name).getName());
                }
            }
        }
        assertThat(fonts).isNotEmpty().allMatch(f -> f.startsWith("Times-"));

        String text = READER.extract(pdf);
        assertThat(text).startsWith("Amina Otieno").contains("Education", "Work experience", "Projects", "Activities",
                "Certifications", "Skills", "Referees", CvLayout.ON_REQUEST, "R, SQL, Power BI");
        // the platform's reader reads it in order, one line after another
        assertThat(text.indexOf("Data intern")).isLessThan(text.indexOf("Cleaned household survey data"));
        assertThat(CvAnalysis.firstHeadingIndex(text)).isPositive();
        assertThat(kinds(pdf, text)).doesNotContain("columns", "tables", "text boxes", "header", "headings");
        // nothing of the notice or of a project's status is printed on the CV (FR-13 rule 12)
        assertThat(text).doesNotContain("suggested", "Build it before you send this CV");
    }

    @Test
    void theWordFileNamesTimesNewRomanHasOneColumnAndNoTableAndReadsBackThroughThePlatformsOwnReader() throws Exception {
        byte[] docx = CvDocx.render(CvLayout.blocks(document(), DETAILS));

        String body = part(docx, "word/document.xml");
        String styles = part(docx, "word/styles.xml");
        assertThat(styles).contains("w:ascii=\"Times New Roman\"");
        assertThat(body).contains("w:ascii=\"Times New Roman\"").doesNotContain("<w:tbl", "w:num=\"2\"", "txbxContent",
                "w:headerReference", "<w:color w:val=\"FF");
        // every run names the font and black
        int runs = body.split("<w:r>", -1).length - 1;
        assertThat(body.split("w:ascii=\"Times New Roman\"", -1).length - 1).isEqualTo(runs);
        assertThat(body.split("<w:color w:val=\"000000\"/>", -1).length - 1).isEqualTo(runs);

        String text = READER.extract(docx);
        assertThat(text).startsWith("Amina Otieno").contains("Work experience", "Projects", "Skills", "Referees");
        assertThat(kinds(docx, text)).doesNotContain("columns", "tables", "text boxes", "header", "headings");
    }

    /**
     * FR-13 rule 26 (Decision 137): the Preview, the downloaded file and the text coaching reads agree. One CV is kept as a fixture
     * beside the frontend's tests, with the blocks it is laid out as: the layout here must make exactly those blocks (the frontend's
     * cvBlocks.test.js holds the Preview to the same list), and the PDF and the Word file, read back through the platform's own CV
     * reader as coaching reads them, must hold every block's words in that order.
     */
    @Test
    @SuppressWarnings("unchecked")
    void thePreviewTheDownloadAndThePlainTextAreMadeFromTheSameBlocksAndAgree() throws Exception {
        Map<String, Object> fixture = tools.jackson.databind.json.JsonMapper.builder().build().readValue(
                java.nio.file.Files.readString(java.nio.file.Path.of("..", "frontend", "src", "test", "cvAgreement.json")), Map.class);
        List<Entry> entries = ((List<Map<String, Object>>) fixture.get("entries")).stream().map(e -> new Entry(
                ((Number) e.get("id")).longValue(), (String) e.get("kind"), (String) e.get("title"), (String) e.get("organisation"),
                (String) e.get("start"), (String) e.get("end"), (List<String>) e.get("lines"), (String) e.get("link"),
                (String) e.get("status"), "form", null, AT, AT, (String) e.get("location"))).toList();
        Map<String, Object> typed = (Map<String, Object>) fixture.get("details");
        CvLayout.Details details = new CvLayout.Details((String) typed.get("name"), (List<String>) typed.get("contact"),
                (List<List<String>>) typed.get("referees"));
        CvVersions.Document document = new CvVersions.Document(new CvVersions.Version(1, "Treasury trainee", null, null,
                (String) fixture.get("profile"), entries.stream().map(Entry::id).toList(), Map.of(), AT, AT), entries);

        List<CvLayout.Block> blocks = CvLayout.blocks(document, details);

        List<Map<String, Object>> expected = (List<Map<String, Object>>) fixture.get("blocks");
        assertThat(blocks.stream().map(b -> b.style().name() + ": " + b.text()).toList())
                .as("the layout makes the fixture's blocks, which the Preview is held to as well")
                .isEqualTo(expected.stream().map(b -> b.get("style") + ": " + b.get("text")).toList());

        for (byte[] file : List.of(CvPdf.render(blocks), CvDocx.render(blocks))) {
            String text = READER.extract(file).replaceAll("\\s+", " ");
            int from = 0;
            for (CvLayout.Block block : blocks) {
                int at = text.indexOf(block.text().replaceAll("\\s+", " "), from);
                assertThat(at).as("the file holds \"%s\" after what came before it", block.text()).isGreaterThanOrEqualTo(0);
                from = at + block.text().length();
            }
        }
    }

    @Test
    void aLayoutForCoachingHasNoNameContactOrRefereesAndTheAnalysisSaysWhy() {
        List<CvLayout.Block> blocks = CvLayout.blocks(document(), null);
        assertThat(blocks).noneMatch(b -> b.style() == CvLayout.Style.NAME || b.style() == CvLayout.Style.CONTACT);
        assertThat(blocks).noneMatch(b -> b.text().equals("Referees"));
        String text = READER.extract(CvPdf.render(blocks));
        CvAnalysis.Result analysis = CvAnalysis.analyse(text, true);
        assertThat(analysis.shows()).contains(CvAnalysis.DETAILS_AT_DOWNLOAD);
        assertThat(analysis.lookAt()).noneMatch(c -> c.finding().contains("email address") || c.finding().contains("phone number"));
    }

    @Test
    void typedRefereesAreLaidOutAndACharacterTheFontCannotShowDoesNotBreakThePdf() {
        CvLayout.Details details = new CvLayout.Details("Wanjiru 🙂 Kamau", List.of(),
                List.of(List.of("Dr Jane Mwangi", "Lecturer, Strathmore University", "jmwangi@example.com")));
        List<CvLayout.Block> blocks = CvLayout.blocks(document(), details);
        assertThat(blocks.stream().map(CvLayout.Block::text)).contains("Dr Jane Mwangi").doesNotContain(CvLayout.ON_REQUEST);
        String text = READER.extract(CvPdf.render(blocks));
        assertThat(text).contains("Wanjiru ? Kamau", "Dr Jane Mwangi");
        assertThat(CvDocx.escape("A & B <c> \u0001")).isEqualTo("A &amp; B &lt;c&gt; ");
    }

    @SuppressWarnings("unchecked")
    private static List<String> kinds(byte[] file, String text) {
        return ((List<Map<String, Object>>) ScreeningRead.read(file, text, MAX).get("findings")).stream()
                .map(f -> (String) f.get("kind")).toList();
    }

    private static String part(byte[] zip, String name) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.getName().equals(name)) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError("no part " + name);
    }
}
