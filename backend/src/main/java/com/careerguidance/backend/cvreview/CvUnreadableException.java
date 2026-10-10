package com.careerguidance.backend.cvreview;

import org.springframework.http.HttpStatus;

/**
 * UC-05's alternate flow: the uploaded file cannot be read, so the problem is named, a re-upload is invited, and
 * nothing is stored (G-b point 6; specification Part 2, Exceptions). Each reason carries the status and the words the
 * student sees, as sent.
 */
public class CvUnreadableException extends RuntimeException {

    public enum Reason {
        TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE,
                "This file is larger than 5 MB, so it cannot be read. Upload a smaller copy of your CV as a PDF or "
                        + "Word (.docx) file."),
        UNSUPPORTED(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "This file is not a PDF or a Word (.docx) file, so it cannot be read. Save your CV as one of those "
                        + "and upload it again."),
        PASSWORD_PROTECTED(HttpStatus.UNPROCESSABLE_CONTENT,
                "This file is password-protected, so it cannot be read. Remove the password, save it again and "
                        + "upload it."),
        DAMAGED(HttpStatus.UNPROCESSABLE_CONTENT,
                "This file could not be opened. It may be damaged. Save your CV again as a PDF or Word (.docx) file "
                        + "and upload it."),
        TOO_LONG(HttpStatus.UNPROCESSABLE_CONTENT,
                "This CV is longer than 4 pages or 1,000 words, so it cannot be reviewed. Upload a shorter version."),
        NO_TEXT(HttpStatus.UNPROCESSABLE_CONTENT,
                "No text could be found in this file. It may be a scan or a photo, and scanned CVs cannot be read. "
                        + "Upload a PDF or Word file that contains text.");

        private final HttpStatus status;
        private final String message;

        Reason(HttpStatus status, String message) {
            this.status = status;
            this.message = message;
        }

        public HttpStatus status() {
            return status;
        }

        public String message() {
            return message;
        }
    }

    private final Reason reason;

    public CvUnreadableException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public CvUnreadableException(Reason reason, Throwable cause) {
        // The cause's message is not kept: a parser's message can quote the file.
        super(reason.name() + " (" + cause.getClass().getSimpleName() + ")");
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
