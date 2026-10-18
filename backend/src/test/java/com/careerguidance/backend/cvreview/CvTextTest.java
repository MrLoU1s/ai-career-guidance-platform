package com.careerguidance.backend.cvreview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import com.careerguidance.backend.cvreview.CvUnreadableException.Reason;

/**
 * FR-05's reading step and its error taxonomy (specification Part 2, rules 1 to 4 and Exceptions; G-b acceptance test
 * 2). Every file is generated here; none is a real CV.
 */
class CvTextTest {

    static final CvReviewProperties LIMITS = new CvReviewProperties(DataSize.ofMegabytes(5), 4, 20, 1000, 2, 1000,
            Duration.ofSeconds(300), java.util.List.of("cv-content"));

    private final CvText reader = new CvText(LIMITS);

    // ===== what is read =======================================================================================

    @Test
    void aTextPdfIsReadLineByLineAndItsMetadataIsNotText() {
        String text = reader.extract(CvFixtures.textPdf(CvFixtures.CV_LINES));

        assertThat(text).contains("- Helped with data entry duties")
                .contains("Skills: MS Office, teamwork, SQL, communication, Python")
                .doesNotContain(CvFixtures.MARKER);
        assertThat(text.lines()).contains("WORK EXPERIENCE");
    }

    @Test
    void aDocxIsReadWithItsHeaderFirstAndItsMetadataIsNotText() {
        String text = reader.extract(CvFixtures.docx(CvFixtures.CV_LINES.subList(2, CvFixtures.CV_LINES.size()),
                "Wanjiru Example | wanjiru.example@example.com"));

        assertThat(text.lines().findFirst()).hasValue("Wanjiru Example | wanjiru.example@example.com");
        assertThat(text).contains("- Built a web app in Django that records attendance for 120 students")
                .doesNotContain(CvFixtures.MARKER);
    }

    @Test
    void aDocxTableCellsBreaksAndTabsBecomeLinesAndSpacesAndATextBoxIsReadOnce() {
        String body = "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Skills</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>Python</w:t><w:tab/><w:t>Java</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:t>Line one</w:t><w:br/><w:t>Line two</w:t></w:r></w:p>"
                + "<w:p><w:r><mc:AlternateContent><mc:Choice Requires=\"wps\"><w:txbxContent><w:p><w:r>"
                + "<w:t>Text box words</w:t></w:r></w:p></w:txbxContent></mc:Choice><mc:Fallback><w:txbxContent><w:p>"
                + "<w:r><w:t>Text box words</w:t></w:r></w:p></w:txbxContent></mc:Fallback></mc:AlternateContent>"
                + "</w:r></w:p>"
                + "<w:p><w:r><w:t>" + CvFixtures.words(20) + "</w:t></w:r></w:p>";
        String text = reader.extract(CvFixtures.zip(Map.of("word/document.xml", CvFixtures.document(body))));

        assertThat(text.lines()).containsSubsequence("Skills", "Python Java", "Line one", "Line two");
        assertThat(text.split("Text box words", -1)).hasSize(2);
    }

    @Test
    void whitespaceInsideALineIsCollapsedAndBlankLinesAreKeptSingle() {
        assertThat(CvText.normalise("  a \t b  \n\n\n c  d \n\n")).isEqualTo("a b\n\nc d");
    }

    // ===== what is refused, and why (each nothing stored: see the integration test) ==========================

    @Test
    void aFileOverTheLimitIsTooLarge() {
        assertRefused(new byte[(int) DataSize.ofMegabytes(5).toBytes() + 1], Reason.TOO_LARGE);
    }

    @Test
    void anythingButAPdfOrADocxIsUnsupportedWhateverItIsCalled() {
        assertRefused("Plain text pretending to be a CV, saved as cv.pdf".getBytes(StandardCharsets.UTF_8),
                Reason.UNSUPPORTED);
        assertRefused(new byte[0], Reason.UNSUPPORTED);
        // A ZIP that is not a Word document: a spreadsheet, a presentation or an archive.
        assertRefused(CvFixtures.zip(Map.of("xl/workbook.xml", "<workbook/>")), Reason.UNSUPPORTED);
        // An old binary .doc is an OLE2 file without encryption data.
        assertRefused(CvFixtures.ole2(false), Reason.UNSUPPORTED);
    }

    @Test
    void aPasswordProtectedFileIsNamedAsSuch() {
        assertRefused(CvFixtures.passwordPdf(), Reason.PASSWORD_PROTECTED);
        assertRefused(CvFixtures.noExtractionPdf(), Reason.PASSWORD_PROTECTED);
        // An encrypted Word document is an OLE2 container holding EncryptionInfo.
        assertRefused(CvFixtures.ole2(true), Reason.PASSWORD_PROTECTED);
    }

    @Test
    void aScanHasNoText() {
        assertRefused(CvFixtures.imageOnlyPdf(), Reason.NO_TEXT);
        assertRefused(CvFixtures.textPdf(List.of(CvFixtures.words(19))), Reason.NO_TEXT);
    }

    @Test
    void moreThanFourPagesOrMoreThanAThousandWordsIsTooLong() {
        assertRefused(CvFixtures.pdfWithPages(5), Reason.TOO_LONG);
        assertThat(reader.extract(CvFixtures.pdfWithPages(4))).contains("WORK EXPERIENCE");
        assertRefused(CvFixtures.docx(List.of(CvFixtures.words(1001)), null), Reason.TOO_LONG);
        assertThat(CvText.words(reader.extract(CvFixtures.docx(List.of(CvFixtures.words(1000)), null)))).isEqualTo(1000);
    }

    @Test
    void aDamagedFileCannotBeOpened() {
        assertRefused("%PDF-1.7\nthis is not a PDF body".getBytes(StandardCharsets.US_ASCII), Reason.DAMAGED);
        assertRefused(new byte[] {'P', 'K', 3, 4, 9, 9, 9, 9}, Reason.DAMAGED);
        assertRefused(CvFixtures.zip(Map.of("word/document.xml", "<w:document><unclosed>")), Reason.DAMAGED);
    }

    @Test
    void aDocxThatDeclaresADtdOrAnEntityIsRefusedAndNothingIsExpanded() {
        String withEntity = "<?xml version=\"1.0\"?><!DOCTYPE w:document [<!ENTITY x \"" + "y".repeat(50)
                + "\">]><w:document xmlns:w=\"" + CvFixtures.W + "\"><w:body><w:p><w:r><w:t>&x;</w:t></w:r></w:p>"
                + "</w:body></w:document>";
        assertRefused(CvFixtures.zip(Map.of("word/document.xml", withEntity)), Reason.DAMAGED);
        String external = "<?xml version=\"1.0\"?><!DOCTYPE w:document SYSTEM \"http://localhost:1/x.dtd\">"
                + CvFixtures.document("<w:p><w:r><w:t>" + CvFixtures.words(30) + "</w:t></w:r></w:p>")
                        .substring("<?xml version=\"1.0\" encoding=\"UTF-8\"?>".length());
        assertRefused(CvFixtures.zip(Map.of("word/document.xml", external)), Reason.DAMAGED);
    }

    @Test
    void aZipBombStopsAtTheLimitAndSoDoTooManyEntries() {
        // Six megabytes of one character compress to a few kilobytes: well under the 5 MB file limit.
        byte[] bomb = CvFixtures.zipBytes(Map.of("word/document.xml",
                CvFixtures.document("<w:p><w:r><w:t>" + "a".repeat(6 * 1024 * 1024) + "</w:t></w:r></w:p>")
                        .getBytes(StandardCharsets.UTF_8)));
        assertThat(bomb.length).isLessThan(1024 * 1024);
        assertRefused(bomb, Reason.DAMAGED);

        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i <= DocxText.MAX_ENTRIES; i++) {
            many.put("part" + i + ".xml", "<x/>");
        }
        many.put("word/document.xml", CvFixtures.document("<w:p><w:r><w:t>" + CvFixtures.words(30) + "</w:t></w:r></w:p>"));
        assertRefused(CvFixtures.zip(many), Reason.DAMAGED);
    }

    private void assertRefused(byte[] file, Reason reason) {
        assertThatThrownBy(() -> reader.extract(file)).isInstanceOf(CvUnreadableException.class)
                .extracting(e -> ((CvUnreadableException) e).reason()).isEqualTo(reason);
    }
}
