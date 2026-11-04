package com.careerguidance.backend.record;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import com.careerguidance.backend.record.CvLayout.Block;
import com.careerguidance.backend.record.CvLayout.Style;

/**
 * A CV's blocks as a PDF (FR-13 rule 9): A4, one column, black on white, in the PDF standard's built-in Times (Times-Roman and
 * Times-Bold, which every reader shows as Times New Roman's metric twin and embeds nothing). Each line starts at the left margin or at
 * the bullet's indent, so nothing sits side by side and screening software reads it in order. A character the standard font cannot
 * show is drawn as "?" rather than failing the file.
 */
public final class CvPdf {

    private static final float MARGIN = 56.7f; // 2 cm
    private static final float BULLET_INDENT = 14f;
    private static final String BULLET = "•";

    private CvPdf() {
    }

    public static byte[] render(List<Block> blocks) {
        PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            pdf.getDocumentInformation().setTitle("CV");
            Writer writer = new Writer(pdf, regular, bold);
            Style previous = null;
            for (Block block : blocks) {
                writer.block(block, previous);
                previous = block.style();
            }
            writer.close();
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final class Writer {

        private final PDDocument pdf;
        private final PDType1Font regular;
        private final PDType1Font bold;
        private final float width = PDRectangle.A4.getWidth() - 2 * MARGIN;
        private PDPageContentStream page;
        private float y;

        Writer(PDDocument pdf, PDType1Font regular, PDType1Font bold) throws IOException {
            this.pdf = pdf;
            this.regular = regular;
            this.bold = bold;
            newPage();
        }

        void block(Block block, Style previous) throws IOException {
            float size = switch (block.style()) {
                case NAME -> 16f;
                case HEADING -> 12.5f;
                default -> 11f;
            };
            PDType1Font font = switch (block.style()) {
                case NAME, HEADING, ENTRY_TITLE -> bold;
                default -> regular;
            };
            float before = switch (block.style()) {
                case HEADING -> previous == null ? 0 : 12f;
                case ENTRY_TITLE -> previous == Style.HEADING ? 2f : 7f;
                case CONTACT -> 2f;
                default -> 1f;
            };
            boolean bullet = block.style() == Style.BULLET;
            float indent = bullet ? BULLET_INDENT : 0;
            List<String> lines = wrap(safe(font, block.text()), font, size, width - indent);
            float leading = size * 1.2f;
            y -= before;
            for (int i = 0; i < lines.size(); i++) {
                if (y - leading < MARGIN) {
                    newPage();
                }
                y -= leading;
                if (bullet && i == 0) {
                    text(regular, size, MARGIN + 3, BULLET);
                }
                text(font, size, MARGIN + indent, lines.get(i));
            }
            if (block.style() == Style.HEADING) {
                y -= 2f;
                page.setLineWidth(0.5f);
                page.moveTo(MARGIN, y);
                page.lineTo(MARGIN + width, y);
                page.stroke();
                y -= 2f;
            }
        }

        private void text(PDType1Font font, float size, float x, String line) throws IOException {
            page.beginText();
            page.setFont(font, size);
            page.newLineAtOffset(x, y);
            page.showText(line);
            page.endText();
        }

        private void newPage() throws IOException {
            if (page != null) {
                page.close();
            }
            PDPage next = new PDPage(PDRectangle.A4);
            pdf.addPage(next);
            page = new PDPageContentStream(pdf, next);
            page.setNonStrokingColor(0f, 0f, 0f);
            page.setStrokingColor(0f, 0f, 0f);
            y = PDRectangle.A4.getHeight() - MARGIN;
        }

        void close() throws IOException {
            page.close();
        }
    }

    /** The text with every character the font cannot encode replaced by "?". */
    static String safe(PDType1Font font, String text) {
        StringBuilder out = new StringBuilder();
        text.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                out.append(ch);
            } catch (IllegalArgumentException | IOException e) {
                out.append('?');
            }
        });
        return out.toString();
    }

    /** Lines no wider than {@code max}, broken at spaces; a word wider than a line is broken where it must be. */
    static List<String> wrap(String text, PDType1Font font, float size, float max) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (width(font, size, candidate) <= max) {
                line.setLength(0);
                line.append(candidate);
                continue;
            }
            if (!line.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
            }
            String rest = word;
            while (width(font, size, rest) > max && rest.length() > 1) {
                int cut = rest.length() - 1;
                while (cut > 1 && width(font, size, rest.substring(0, cut)) > max) {
                    cut--;
                }
                lines.add(rest.substring(0, cut));
                rest = rest.substring(cut);
            }
            line.append(rest);
        }
        if (!line.isEmpty() || lines.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    private static float width(PDType1Font font, float size, String text) throws IOException {
        return font.getStringWidth(text) / 1000f * size;
    }
}
