package com.careerguidance.backend.cvcoaching;

import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import com.careerguidance.backend.cvcoaching.CvUnreadableException.Reason;

/**
 * A PDF's text through Apache PDFBox (Decision 58, R1(c)). The document is loaded from the byte array with a
 * memory-only cache, so nothing of it touches the disk. PDFBox has no JavaScript engine: a PDF's embedded scripts are
 * data it never runs.
 */
final class PdfText {

    private PdfText() {
    }

    static String extract(byte[] file, int maxPages) {
        try (PDDocument document = Loader.loadPDF(file, "", null, null, IOUtils.createMemoryOnlyStreamCache())) {
            // An owner password that forbids copying text is honoured as a password: the author locked the text.
            if (document.isEncrypted() && !document.getCurrentAccessPermission().canExtractContent()) {
                throw new CvUnreadableException(Reason.PASSWORD_PROTECTED);
            }
            if (document.getNumberOfPages() > maxPages) {
                throw new CvUnreadableException(Reason.TOO_LONG);
            }
            return new PDFTextStripper().getText(document);
        } catch (InvalidPasswordException e) {
            throw new CvUnreadableException(Reason.PASSWORD_PROTECTED, e);
        } catch (IOException | RuntimeException e) {
            if (e instanceof CvUnreadableException unreadable) {
                throw unreadable;
            }
            throw new CvUnreadableException(Reason.DAMAGED, e);
        }
    }
}
