package com.careerguidance.backend.cvcoaching;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.cvcoaching.CvUnreadableException.Reason;

import jakarta.servlet.http.HttpServletRequest;

/**
 * CV coaching, student only (v2 plan 6.11; Decision 98): start a run, list runs, open one; keep, list, open and delete job
 * descriptions. Everything is the caller's own, from the token's subject; another student's answers 404 (NFR-05).
 *
 * <p>A CV, or an uploaded job description, is the raw request body, never a multipart part (Decision 58, R1): the file name is never
 * sent, and no framework step writes the file to disk. The body is read into memory up to the limit and no further.
 */
@RestController
@PreAuthorize("hasRole('STUDENT')")
public class CoachingController {

    private final CoachingRuns runs;
    private final JobDescriptions jobs;
    private final long maxBytes;

    public CoachingController(CoachingRuns runs, JobDescriptions jobs, CoachingProperties limits) {
        this.runs = runs;
        this.jobs = jobs;
        this.maxBytes = limits.maxBytes().toBytes();
    }

    /** Starts a run against a career, a kept job description, or both; returns its id at once (C6). */
    @PostMapping("/api/cv-coaching")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Long> start(@AuthenticationPrincipal Jwt token, @RequestParam(name = "careerId", required = false) String careerId,
            @RequestParam(name = "jobDescriptionId", required = false) Long jobDescriptionId, HttpServletRequest request)
            throws IOException {
        return Map.of("coachingRunId", runs.start(ownerOf(token), bounded(request, maxBytes), careerId, jobDescriptionId));
    }

    @GetMapping("/api/cv-coaching")
    public List<CoachingRunView.Summary> list(@AuthenticationPrincipal Jwt token) {
        return runs.list(ownerOf(token));
    }

    /** The run as it now stands: read again by the screen until its status is no longer RUNNING. */
    @GetMapping("/api/cv-coaching/{coachingRunId}")
    public CoachingRunView open(@AuthenticationPrincipal Jwt token, @PathVariable long coachingRunId) {
        return runs.open(ownerOf(token), coachingRunId);
    }

    /** A pasted job description: {title (optional), text}. */
    public record Pasted(String title, String text) {
    }

    @PostMapping("/api/job-descriptions")
    @ResponseStatus(HttpStatus.CREATED)
    public JobDescriptions.Summary keep(@AuthenticationPrincipal Jwt token, @RequestBody Pasted pasted) {
        return jobs.keep(ownerOf(token), pasted.title(), pasted.text());
    }

    /** An uploaded job description: a PDF, a DOCX or a text file as the raw body; its title, if any, in the query. */
    @PostMapping("/api/job-descriptions/upload")
    @ResponseStatus(HttpStatus.CREATED)
    public JobDescriptions.Summary upload(@AuthenticationPrincipal Jwt token,
            @RequestParam(name = "title", required = false) String title, HttpServletRequest request) throws IOException {
        return jobs.keepFile(ownerOf(token), title, bounded(request, maxBytes));
    }

    @GetMapping("/api/job-descriptions")
    public List<JobDescriptions.Summary> jobs(@AuthenticationPrincipal Jwt token) {
        return jobs.list(ownerOf(token));
    }

    @GetMapping("/api/job-descriptions/{jobDescriptionId}")
    public JobDescriptions.Full job(@AuthenticationPrincipal Jwt token, @PathVariable long jobDescriptionId) {
        return jobs.open(ownerOf(token), jobDescriptionId);
    }

    @DeleteMapping("/api/job-descriptions/{jobDescriptionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt token, @PathVariable long jobDescriptionId) {
        jobs.delete(ownerOf(token), jobDescriptionId);
    }

    /**
     * How much of a refused body is read and thrown away before the refusal is sent, the same as Tomcat's own
     * {@code server.tomcat.max-swallow-size}. A client that sends a file finishes sending before it reads the answer, and the proxy
     * stops reading once the backend has answered, so a refusal sent mid-upload never reached the client (Stage 1's checkpoint,
     * 2026-10-10). Beyond this the refusal is sent at once: a stranger cannot make the server read without end.
     */
    static final long DRAIN_LIMIT = 16L * 1024 * 1024;

    /** The body, read into memory up to the limit; a longer one is refused with "too large" and nothing of it is kept. */
    public static byte[] bounded(HttpServletRequest request, long maxBytes) throws IOException {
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
