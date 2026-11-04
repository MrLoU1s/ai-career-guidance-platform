package com.careerguidance.backend.record;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.careerguidance.backend.record.CvLayout.Block;

/**
 * A CV's blocks as a Word file (FR-13 rule 9), built from its parts with no library, as {@code DocxText} reads them: one section of
 * one column on A4, every run in black Times New Roman, named in the file's default style and on each run so any word processor
 * shows it so. No table, text box, header, footer, image or colour: what screening software would read out of order (Decision 106(g))
 * is never there to begin with.
 */
public final class CvDocx {

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String FONT = "<w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:cs=\"Times New Roman\" "
            + "w:eastAsia=\"Times New Roman\"/>";

    private CvDocx() {
    }

    public static byte[] render(List<Block> blocks) {
        StringBuilder body = new StringBuilder();
        CvLayout.Style previous = null;
        for (Block block : blocks) {
            body.append(paragraph(block, previous));
            previous = block.style();
        }
        String document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<w:document xmlns:w=\"" + W + "\"><w:body>"
                + body + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" "
                + "w:left=\"1134\" w:header=\"709\" w:footer=\"709\" w:gutter=\"0\"/><w:cols w:space=\"708\"/></w:sectPr></w:body>"
                + "</w:document>";
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "[Content_Types].xml", CONTENT_TYPES);
            put(zip, "_rels/.rels", ROOT_RELS);
            put(zip, "word/_rels/document.xml.rels", DOCUMENT_RELS);
            put(zip, "word/styles.xml", STYLES);
            put(zip, "word/document.xml", document);
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String paragraph(Block block, CvLayout.Style previous) {
        int size = switch (block.style()) {
            case NAME -> 32;
            case HEADING -> 25;
            default -> 22;
        };
        boolean bold = switch (block.style()) {
            case NAME, HEADING, ENTRY_TITLE -> true;
            default -> false;
        };
        int before = switch (block.style()) {
            case HEADING -> previous == null ? 0 : 240;
            case ENTRY_TITLE -> previous == CvLayout.Style.HEADING ? 40 : 140;
            default -> 0;
        };
        StringBuilder p = new StringBuilder("<w:p><w:pPr>");
        if (block.style() == CvLayout.Style.HEADING) {
            p.append("<w:keepNext/><w:pBdr><w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"1\" w:color=\"000000\"/></w:pBdr>");
        }
        p.append("<w:spacing w:before=\"").append(before).append("\" w:after=\"").append(block.style() == CvLayout.Style.HEADING
                ? 60 : 20).append("\"/>");
        if (block.style() == CvLayout.Style.BULLET) {
            p.append("<w:ind w:left=\"284\" w:hanging=\"284\"/>");
        }
        p.append("</w:pPr><w:r><w:rPr>").append(FONT);
        if (bold) {
            p.append("<w:b/>");
        }
        p.append("<w:color w:val=\"000000\"/><w:sz w:val=\"").append(size).append("\"/><w:szCs w:val=\"").append(size)
                .append("\"/></w:rPr>");
        if (block.style() == CvLayout.Style.BULLET) {
            p.append("<w:t>•</w:t><w:tab/>");
        }
        p.append("<w:t xml:space=\"preserve\">").append(escape(block.text())).append("</w:t></w:r></w:p>");
        return p.toString();
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder();
        text.codePoints().forEach(cp -> {
            switch (cp) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> {
                    // XML 1.0 allows tab, newline and carriage return, and no other control character
                    if (cp >= 0x20 || cp == 0x9) {
                        out.appendCodePoint(cp);
                    }
                }
            }
        });
        return out.toString();
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static final String CONTENT_TYPES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\
            <Default Extension="xml" ContentType="application/xml"/>\
            <Override PartName="/word/document.xml" \
            ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>\
            <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>\
            </Types>""";

    private static final String ROOT_RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" \
            Target="word/document.xml"/></Relationships>""";

    private static final String DOCUMENT_RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" \
            Target="styles.xml"/></Relationships>""";

    private static final String STYLES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<w:styles xmlns:w=\"" + W
            + "\"><w:docDefaults><w:rPrDefault><w:rPr>" + FONT + "<w:color w:val=\"000000\"/><w:sz w:val=\"22\"/>"
            + "<w:szCs w:val=\"22\"/><w:lang w:val=\"en-GB\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr>"
            + "<w:spacing w:after=\"20\" w:line=\"259\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
            + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:rPr>" + FONT
            + "</w:rPr></w:style></w:styles>";
}
