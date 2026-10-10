package com.careerguidance.backend.cvreview;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.cvreview.CvUnreadableException.Reason;

import jakarta.servlet.http.HttpServletRequest;

/**
 * FR-05 / UC-05, student only: submit a CV for review, list past reviews, and open one read-only (G-h). Every review is
 * the caller's own, from the token's subject; another student's answers 404 (NFR-05). There is no delete, export,
 * rename, share or re-run endpoint: G-h point 6 makes each a non-feature.
 *
 * <p>The CV is the raw request body, never a multipart part (Decision 58, R1): the file name is never sent, and no
 * framework step writes the file to disk. The body is read into memory up to the limit and no further.
 */
@RestController
@RequestMapping("/api/cv-reviews")
@PreAuthorize("hasRole('STUDENT')")
public class CvReviewController {

    private final CvReviewService reviews;
    private final long maxBytes;

    public CvReviewController(CvReviewService reviews, CvReviewProperties limits) {
        this.reviews = reviews;
        this.maxBytes = limits.maxBytes().toBytes();
    }

    /** The review, or the reason the file could not be read; nothing is stored unless a review is returned. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CvReviewView review(@AuthenticationPrincipal Jwt token,
            @RequestParam(name = "careerId", required = false) String careerId, HttpServletRequest request)
            throws IOException {
        return reviews.review(ownerOf(token), bounded(request, maxBytes), careerId);
    }

    @GetMapping
    public List<CvReviewView.Summary> list(@AuthenticationPrincipal Jwt token) {
        return reviews.list(ownerOf(token));
    }

    @GetMapping("/{cvReviewId}")
    public CvReviewView open(@AuthenticationPrincipal Jwt token, @PathVariable long cvReviewId) {
        return reviews.open(ownerOf(token), cvReviewId);
    }

    /**
     * How much of a refused body is read and thrown away before the refusal is sent, the same as Tomcat's own
     * {@code server.tomcat.max-swallow-size}. A client that sends a file finishes sending before it reads the answer,
     * and the proxy stops reading once the backend has answered, so a refusal sent mid-upload never reached the client
     * (found at Stage 1's checkpoint, 2026-10-10: a 6 MB upload through Caddy got its 413 in 37 ms on the server and
     * nothing at the client). Beyond this the refusal is sent at once: a stranger cannot make the server read without end.
     */
    static final long DRAIN_LIMIT = 16L * 1024 * 1024;

    /**
     * The body, read into memory up to the limit. A longer one is refused with "too large"; up to {@link #DRAIN_LIMIT}
     * the rest is read and discarded first, a buffer at a time, so the student's browser receives the answer. Nothing
     * of a refused body is kept.
     */
    static byte[] bounded(HttpServletRequest request, long maxBytes) throws IOException {
        long declared = request.getContentLengthLong();
        try (InputStream in = request.getInputStream()) {
            if (declared > maxBytes) {
                if (declared <= DRAIN_LIMIT) {
                    drain(in, DRAIN_LIMIT);
                }
                throw new CvUnreadableException(Reason.TOO_LARGE);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    drain(in, DRAIN_LIMIT - total);
                    throw new CvUnreadableException(Reason.TOO_LARGE);
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    /** Reads and discards at most {@code budget} bytes, stopping early at the end of the body. */
    private static void drain(InputStream in, long budget) throws IOException {
        byte[] buffer = new byte[8192];
        long left = budget;
        int read;
        while (left > 0 && (read = in.read(buffer, 0, (int) Math.min(buffer.length, left))) != -1) {
            left -= read;
        }
    }

    private static Long ownerOf(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
