package com.careerguidance.backend.cvcoaching;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.cvcoaching.CoachingExceptions.JobDescriptionUnusable;
import com.careerguidance.backend.cvcoaching.CoachingExceptions.NotFound;

/**
 * The job descriptions a student keeps (v2 plan 6.11, C1; Decision 98): pasted or uploaded (PDF, DOCX or text), listed, used again,
 * deleted, and deleted with the account (FR-10). Always the caller's own; another student's is the same 404 as one that never was.
 * Nothing of a job description's text is logged.
 */
public class JobDescriptions {

    public record Summary(long jobDescriptionId, String title, Instant createdAt, int words) {
    }

    public record Full(long jobDescriptionId, String title, String text, Instant createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final CvText reader;
    private final CoachingProperties limits;
    private final Clock clock;

    public JobDescriptions(JdbcTemplate jdbc, CoachingProperties limits, Clock clock) {
        this.jdbc = jdbc;
        this.limits = limits;
        this.clock = clock;
        // A job description is read like a CV, and may also be plain text; its own limits are its length in characters.
        this.reader = new CvText(limits.maxBytes().toBytes(), limits.maxPages(), limits.jobMinWords(), Integer.MAX_VALUE);
    }

    /** Keeps a pasted job description. */
    public Summary keep(long userId, String title, String text) {
        String clean = CvText.normalise(text == null ? "" : text);
        if (CvText.words(clean) < limits.jobMinWords()) {
            throw new JobDescriptionUnusable("This job description is too short to read requirements from. Paste the whole "
                    + "description, with what the job asks for.");
        }
        return store(userId, title, clean);
    }

    /** Keeps an uploaded one: a PDF, a DOCX or a text file, read in memory and never stored as a file. */
    public Summary keepFile(long userId, String title, byte[] file) {
        String text = reader.extract(file, true);
        return store(userId, title, text);
    }

    private Summary store(long userId, String title, String text) {
        if (text.length() > limits.jobMaxChars()) {
            throw new JobDescriptionUnusable("This job description is longer than " + String.format("%,d", limits.jobMaxChars())
                    + " characters. Paste the part that describes the job and what it asks for.");
        }
        String name = titleOf(title, text);
        Instant now = clock.instant();
        Long id = jdbc.queryForObject("INSERT INTO job_descriptions (user_id, title, text, created_at) VALUES (?, ?, ?, ?) "
                + "RETURNING job_description_id", Long.class, userId, name, text, Timestamp.from(now));
        return new Summary(id, name, now, CvText.words(text));
    }

    /** The student's own name for it, or the description's first line, cut to 120 characters. */
    static String titleOf(String title, String text) {
        String t = title == null ? "" : CoachingSteps.clean(title, 120);
        if (t.isEmpty()) {
            t = CoachingSteps.clean(text.strip().split("\n", 2)[0], 120);
        }
        return t.isEmpty() ? "Job description" : t;
    }

    public List<Summary> list(long userId) {
        return jdbc.query("SELECT job_description_id, title, text, created_at FROM job_descriptions WHERE user_id = ? "
                + "ORDER BY created_at DESC, job_description_id DESC", (rs, i) -> new Summary(rs.getLong(1), rs.getString(2),
                        rs.getTimestamp(4).toInstant(), CvText.words(rs.getString(3))), userId);
    }

    public Full open(long userId, long id) {
        return jdbc.query("SELECT job_description_id, title, text, created_at FROM job_descriptions WHERE job_description_id = ? "
                + "AND user_id = ?", (rs, i) -> new Full(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getTimestamp(4).toInstant()), id, userId).stream().findFirst().orElseThrow(NotFound::new);
    }

    /** Deleted at once; a run made from it keeps its own copy of the text, so its quotes can still be checked. */
    public void delete(long userId, long id) {
        if (jdbc.update("DELETE FROM job_descriptions WHERE job_description_id = ? AND user_id = ?", id, userId) == 0) {
            throw new NotFound();
        }
    }
}
