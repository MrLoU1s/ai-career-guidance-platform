package com.careerguidance.backend.cvcoaching;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Made-up CV files, generated when a test runs (the sprint's rule: never commit a real person's CV). The people, the
 * addresses and the employers are invented; every address is under {@code example.com}.
 */
final class CvFixtures {

    /** A marker that sits in the file's metadata, never in its text: how "the file exists nowhere" is shown (R5). */
    static final String MARKER = "MARKER-7f3a9c-NOT-TEXT";

    static final List<String> CV_LINES = List.of(
            "Wanjiru Example",
            "Nairobi | 07xx xxx xxx | wanjiru.example@example.com",
            "PERSONAL STATEMENT",
            "Third-year computer science student who wants to grow in a dynamic organisation.",
            "WORK EXPERIENCE",
            "IT Intern, Example Logistics Ltd, May 2025 - August 2025",
            "- Helped with data entry duties",
            "- Built a web app in Django that records attendance for 120 students",
            "SKILLS",
            "Skills: MS Office, teamwork, SQL, communication, Python",
            "EDUCATION",
            "Bachelor of Science in Computer Science, University of Nairobi, 2023 - 2027");

    private CvFixtures() {
    }

    static String cvText() {
        return String.join("\n", CV_LINES);
    }

    static byte[] textPdf(List<String> lines) {
        return pdf(lines, 1, null, null, false);
    }

    static byte[] pdfWithPages(int pages) {
        return pdf(CV_LINES, pages, null, null, false);
    }

    static byte[] imageOnlyPdf() {
        return pdf(List.of(), 1, null, null, true);
    }

    static byte[] passwordPdf() {
        return pdf(CV_LINES, 1, "user-secret", null, false);
    }

    /** Opens without a password, but its owner forbade copying the text. */
    static byte[] noExtractionPdf() {
        AccessPermission permission = new AccessPermission();
        permission.setCanExtractContent(false);
        return pdf(CV_LINES, 1, "", permission, false);
    }

    private static byte[] pdf(List<String> lines, int pages, String userPassword, AccessPermission permission,
            boolean drawBoxInstead) {
        try (PDDocument document = new PDDocument()) {
            PDDocumentInformation info = new PDDocumentInformation();
            info.setTitle(MARKER);
            document.setDocumentInformation(info);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int p = 0; p < pages; p++) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    if (drawBoxInstead) {
                        // What a scan looks like to a text reader: marks on the page, no text.
                        content.addRect(50, 500, 400, 200);
                        content.fill();
                        continue;
                    }
                    content.beginText();
                    content.setFont(font, 11);
                    content.newLineAtOffset(50, 740);
                    content.setLeading(14);
                    for (String line : lines) {
                        content.showText(line);
                        content.newLine();
                    }
                    content.endText();
                }
            }
            if (userPassword != null) {
                StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-secret", userPassword,
                        permission == null ? new AccessPermission() : permission);
                policy.setEncryptionKeyLength(128);
                document.protect(policy);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A Word document: its body paragraphs, a header line, and a core property carrying the marker. */
    static byte[] docx(List<String> bodyParagraphs, String headerLine) {
        StringBuilder body = new StringBuilder();
        for (String paragraph : bodyParagraphs) {
            body.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(escape(paragraph)).append("</w:t></w:r></w:p>");
        }
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        parts.put("docProps/core.xml", "<?xml version=\"1.0\"?><cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>" + MARKER + "</dc:title></cp:coreProperties>");
        parts.put("word/document.xml", document(body.toString()));
        if (headerLine != null) {
            parts.put("word/header1.xml", "<?xml version=\"1.0\"?><w:hdr xmlns:w=\"" + W + "\"><w:p><w:r><w:t>"
                    + escape(headerLine) + "</w:t></w:r></w:p></w:hdr>");
        }
        return zip(parts);
    }

    static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    static String document(String bodyXml) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"" + W + "\" "
                + "xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\"><w:body>" + bodyXml
                + "</w:body></w:document>";
    }

    static byte[] zip(Map<String, String> parts) {
        Map<String, byte[]> bytes = new LinkedHashMap<>();
        parts.forEach((name, text) -> bytes.put(name, text.getBytes(StandardCharsets.UTF_8)));
        return zipBytes(bytes);
    }

    static byte[] zipBytes(Map<String, byte[]> parts) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                for (Map.Entry<String, byte[]> part : parts.entrySet()) {
                    zip.putNextEntry(new ZipEntry(part.getKey()));
                    zip.write(part.getValue());
                    zip.closeEntry();
                }
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An OLE2 compound file's signature, with or without the stream an encrypted Office file carries. */
    static byte[] ole2(boolean encrypted) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
                (byte) 0xE1});
        out.writeBytes(new byte[512]);
        if (encrypted) {
            out.writeBytes("EncryptionInfo".getBytes(StandardCharsets.UTF_16LE));
        }
        out.writeBytes(new byte[512]);
        return out.toByteArray();
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String words(int n) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < n; i++) {
            text.append(i == 0 ? "" : " ").append("word").append(i);
        }
        return text.toString();
    }
}
