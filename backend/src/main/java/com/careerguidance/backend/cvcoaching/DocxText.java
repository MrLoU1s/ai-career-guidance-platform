package com.careerguidance.backend.cvcoaching;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.careerguidance.backend.cvcoaching.CvUnreadableException.Reason;

/**
 * A DOCX's text with the JDK alone (Decision 58, R1(d)). A DOCX is a ZIP of XML parts: the body is
 * {@code word/document.xml}, and contact details often sit in a header part. The text is the {@code w:t} runs of each
 * paragraph; paragraphs, table cells and line breaks become line breaks, and tabs become spaces.
 *
 * <p>The hazards of the two formats are bounded here: the archive may hold at most {@link #MAX_ENTRIES} entries and
 * the parts read may expand to at most the file limit in all, so a ZIP bomb stops at the limit; and a part that
 * declares a DTD is refused, so no entity is ever expanded and nothing outside the file is ever fetched.
 */
final class DocxText {

    static final int MAX_ENTRIES = 200;
    static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    /** Word writes a text box twice: once for current readers, once in a fallback for old ones. Only the first is read. */
    private static final String MARKUP_COMPATIBILITY = "http://schemas.openxmlformats.org/markup-compatibility/2006";
    private static final Pattern HEADER = Pattern.compile("word/header\\d*\\.xml");
    private static final Pattern FOOTER = Pattern.compile("word/footer\\d*\\.xml");
    private static final String BODY = "word/document.xml";

    private DocxText() {
    }

    /** A Word document's parts as stored: its headers, its body and its footers, each in name order. */
    record Parts(List<byte[]> headers, byte[] body, List<byte[]> footers) {
    }

    static String extract(byte[] file, long maxExpandedBytes) {
        Parts parts = parts(file, maxExpandedBytes);
        List<byte[]> all = new ArrayList<>(parts.headers());
        all.add(parts.body());
        all.addAll(parts.footers());
        StringBuilder text = new StringBuilder();
        for (byte[] part : all) {
            text.append(textOf(part)).append('\n');
        }
        return text.toString();
    }

    /** The parts read, under the same bounds as {@link #extract}; also read by the screening check (Decision 100(f)). */
    static Parts parts(byte[] file, long maxExpandedBytes) {
        TreeMap<String, byte[]> headers = new TreeMap<>();
        TreeMap<String, byte[]> footers = new TreeMap<>();
        byte[] body = null;
        long expanded = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw new CvUnreadableException(Reason.DAMAGED);
                }
                String name = entry.getName();
                boolean wanted = name.equals(BODY) || HEADER.matcher(name).matches() || FOOTER.matcher(name).matches();
                if (!wanted) {
                    continue;
                }
                byte[] part = readBounded(zip, maxExpandedBytes - expanded);
                expanded += part.length;
                if (name.equals(BODY)) {
                    body = part;
                } else if (HEADER.matcher(name).matches()) {
                    headers.put(name, part);
                } else {
                    footers.put(name, part);
                }
            }
        } catch (IOException e) {
            throw new CvUnreadableException(Reason.DAMAGED, e);
        }
        if (entries == 0) {
            // The ZIP signature, but nothing readable after it: a truncated or broken file, not another format.
            throw new CvUnreadableException(Reason.DAMAGED);
        }
        if (body == null) {
            // A ZIP that is not a Word document: a spreadsheet, a presentation, an OpenDocument file, an archive.
            throw new CvUnreadableException(Reason.UNSUPPORTED);
        }
        return new Parts(List.copyOf(headers.values()), body, List.copyOf(footers.values()));
    }

    /** Reads one entry, refusing it once it passes what is left of the expansion budget. */
    private static byte[] readBounded(ZipInputStream zip, long budget) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        long total = 0;
        while ((read = zip.read(buffer)) != -1) {
            total += read;
            if (total > budget) {
                throw new CvUnreadableException(Reason.DAMAGED);
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    static String textOf(byte[] part) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        StringBuilder text = new StringBuilder();
        int skipDepth = 0;
        boolean inText = false;
        try {
            XMLStreamReader xml = factory.createXMLStreamReader(new ByteArrayInputStream(part));
            while (xml.hasNext()) {
                int event = xml.next();
                switch (event) {
                    case XMLStreamConstants.DTD -> throw new CvUnreadableException(Reason.DAMAGED);
                    case XMLStreamConstants.START_ELEMENT -> {
                        if (skipDepth > 0 || isFallback(xml)) {
                            skipDepth++;
                        } else if (W.equals(xml.getNamespaceURI())) {
                            switch (xml.getLocalName()) {
                                case "t" -> inText = true;
                                case "tab" -> text.append(' ');
                                case "br", "cr" -> text.append('\n');
                                default -> {
                                }
                            }
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        if (skipDepth > 0) {
                            skipDepth--;
                        } else if (W.equals(xml.getNamespaceURI())) {
                            switch (xml.getLocalName()) {
                                case "t" -> inText = false;
                                case "p", "tc" -> text.append('\n');
                                default -> {
                                }
                            }
                        }
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> {
                        if (inText && skipDepth == 0) {
                            text.append(xml.getText());
                        }
                    }
                    case XMLStreamConstants.ENTITY_REFERENCE -> throw new CvUnreadableException(Reason.DAMAGED);
                    default -> {
                    }
                }
            }
        } catch (XMLStreamException e) {
            throw new CvUnreadableException(Reason.DAMAGED, e);
        }
        return text.toString();
    }

    static boolean isFallback(XMLStreamReader xml) {
        return MARKUP_COMPATIBILITY.equals(xml.getNamespaceURI()) && "Fallback".equals(xml.getLocalName());
    }
}
