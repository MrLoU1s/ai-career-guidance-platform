package com.careerguidance.backend.record;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.account.FieldRejectedException;
import com.careerguidance.backend.cvcoaching.CoachingController;
import com.careerguidance.backend.cvcoaching.CoachingProperties;
import com.careerguidance.backend.cvcoaching.CoachingRuns;
import com.careerguidance.backend.targets.Target;
import com.careerguidance.backend.targets.Targets;
import com.careerguidance.backend.record.RecordEntries.Entry;

import jakarta.servlet.http.HttpServletRequest;

/**
 * FR-13, student only: the record (entries, a split CV, "Add to my CV", kept stories) and the CV versions (make, change, reword a
 * line, coach, download). Everything is the caller's own, from the token's subject; another student's is a 404 (NFR-05). A download's
 * name, contact details and referees arrive in the request body, make the file and are dropped: nothing here stores or logs them
 * (FR-13 rule 11), and the file is not kept. A CV to split is the raw body, as coaching takes it (Decision 58, R1).
 */
@RestController
@PreAuthorize("hasRole('STUDENT')")
public class RecordController {

    /** The most a download's details may hold, so a request cannot make a file without end. */
    static final int MAX_NAME = 100;
    static final int MAX_CONTACT = 5;
    static final int MAX_DETAIL = 150;
    static final int MAX_REFEREES = 4;
    static final int MAX_REFEREE_LINES = 4;

    private final RecordEntries record;
    private final CvVersions versions;
    private final RecordSources sources;
    private final CvSplitter splitter;
    private final CvLineRewriter rewriter;
    private final CoachingRuns runs;
    private final CvBuilder builder;
    private final long maxBytes;
    private final Targets targets;

    public RecordController(RecordEntries record, CvVersions versions, RecordSources sources, CvSplitter splitter,
            CvLineRewriter rewriter, CoachingRuns runs, CoachingProperties limits, CvBuilder builder, Targets targets) {
        this.targets = targets;
        this.builder = builder;
        this.record = record;
        this.versions = versions;
        this.sources = sources;
        this.splitter = splitter;
        this.rewriter = rewriter;
        this.runs = runs;
        this.maxBytes = limits.maxBytes().toBytes();
    }

    /** A career's or direction's data as one text the local encoder can fit the record's entries to, in place of an advert. */
    static String targetText(Targets.Resolved target) {
        return target.title() + ". " + String.join(". ", target.skills()) + ". " + String.join(". ", target.knowledge()) + ". "
                + String.join(". ", target.tools()) + ". " + String.join(". ", target.activities());
    }

    // ---- the record --------------------------------------------------------------------------------------------------------

    /** The record and the limits the screen shows. Stories are read from {@code GET /api/stories} only (Decision 138). */
    @GetMapping("/api/record")
    public Map<String, Object> record(@AuthenticationPrincipal Jwt token) {
        long userId = ownerOf(token);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("entries", record.list(userId));
        out.put("maxEntries", RecordEntries.MAX_ENTRIES);
        out.put("maxSkills", RecordEntries.MAX_SKILLS);
        return out;
    }

    /** An entry the student pressed Save on; {@code source} is form, conversation, cv or story (form when absent). */
    @PostMapping("/api/record/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public Entry create(@AuthenticationPrincipal Jwt token, @RequestBody Map<String, Object> body) {
        Object from = body.get("source");
        String source = from == null ? "form" : String.valueOf(from);
        if (!RecordEntries.SAVED_FROM.contains(source)) {
            throw new FieldRejectedException("source", "Choose form, conversation, cv or story.");
        }
        return record.create(ownerOf(token), RecordEntries.inputOf(body), source, null);
    }

    @PutMapping("/api/record/entries/{entryId}")
    public Entry update(@AuthenticationPrincipal Jwt token, @PathVariable long entryId, @RequestBody Map<String, Object> body) {
        return record.update(ownerOf(token), entryId, RecordEntries.inputOf(body));
    }

    public record Status(String status) {
    }

    @PutMapping("/api/record/entries/{entryId}/status")
    public Entry status(@AuthenticationPrincipal Jwt token, @PathVariable long entryId, @RequestBody Status status) {
        return record.setStatus(ownerOf(token), entryId, status == null ? null : status.status());
    }

    @DeleteMapping("/api/record/entries/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt token, @PathVariable long entryId) {
        record.delete(ownerOf(token), entryId);
    }

    /** An uploaded CV divided into proposed entries (FR-13 rule 5); none is stored. */
    @PostMapping("/api/record/split")
    public Map<String, Object> split(@AuthenticationPrincipal Jwt token, HttpServletRequest request) throws IOException {
        return Map.of("entries", splitter.split(ownerOf(token), CoachingController.bounded(request, maxBytes)));
    }

    public record FromCoaching(Long coachingRunId, Integer project) {
    }

    /** "Add to my CV" on a coaching project (FR-13 rule 7). */
    @PostMapping("/api/record/from-coaching")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordSources.Added fromCoaching(@AuthenticationPrincipal Jwt token, @RequestBody FromCoaching body) {
        if (body == null || body.coachingRunId() == null || body.project() == null) {
            throw new FieldRejectedException("project", "Choose a project from a coaching run.");
        }
        return sources.fromCoaching(ownerOf(token), body.coachingRunId(), body.project());
    }

    // ---- the versions ------------------------------------------------------------------------------------------------------

    @GetMapping("/api/cv-versions")
    public List<CvVersions.Version> versions(@AuthenticationPrincipal Jwt token) {
        return versions.list(ownerOf(token));
    }

    /**
     * A new CV and how it starts (FR-13 rule 24; Decision 137).
     *
     * @param start {@code fit}: the entries that fit the job description, found with the local encoder; {@code copy}: what the CV
     *        {@code copyOf} holds, with its wording and profile statement; {@code empty}: nothing; absent: the entries sent
     */
    public record NewCv(String name, Long jobDescriptionId, String profile, List<Long> entries, Map<String, List<String>> wording,
            String start, Long copyOf, String target) {
    }

    /** The new CV, and for {@code fit} whether the encoder chose its entries (false: it holds every entry, and the screen says so). */
    @PostMapping("/api/cv-versions")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createVersion(@AuthenticationPrincipal Jwt token, @RequestBody NewCv body) {
        long userId = ownerOf(token);
        if (body == null) {
            throw new FieldRejectedException("name", "Give the CV a name.");
        }
        String start = body.start() == null ? "" : body.start();
        CvVersions.Spec spec;
        Boolean chosen = null;
        switch (start) {
            case "fit" -> {
                // validated first, so another student's job description is refused before its text is read
                CvVersions.Spec asked = versions.validate(userId, new CvVersions.Spec(body.name(), body.jobDescriptionId(),
                        body.profile(), List.of(), Map.of(), body.target()));
                String advert = asked.jobDescriptionId() == null ? null : versions.jobText(userId, asked.jobDescriptionId());
                if (advert == null && targets != null && asked.target() != null && !asked.target().isEmpty()) {
                    // Decision 149: with no job description, the entries that fit the career or direction it is aimed at
                    advert = targets.resolve(Target.parse(asked.target())).map(RecordController::targetText).orElse(null);
                }
                CvBuilder.Fit fit = builder.fit(userId, advert);
                chosen = fit.chosen();
                spec = new CvVersions.Spec(asked.name(), asked.jobDescriptionId(), asked.profile(), fit.entries(), Map.of(),
                        asked.target());
            }
            case "copy" -> {
                if (body.copyOf() == null) {
                    throw new FieldRejectedException("copyOf", "Choose the CV to copy.");
                }
                CvVersions.Version from = versions.get(userId, body.copyOf());
                spec = new CvVersions.Spec(body.name(), body.jobDescriptionId(), from.profile(), from.entries(), from.wording(),
                        body.target() != null ? body.target() : from.target());
            }
            case "empty" -> spec = new CvVersions.Spec(body.name(), body.jobDescriptionId(), body.profile(), List.of(), Map.of(),
                    body.target());
            case "" -> spec = new CvVersions.Spec(body.name(), body.jobDescriptionId(), body.profile(), body.entries(), body.wording(),
                    body.target());
            default -> throw new FieldRejectedException("start", "Choose fit, copy or empty.");
        }
        CvVersions.Version made = versions.create(userId, spec);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", made.id());
        out.put("name", made.name());
        out.put("jobDescriptionId", made.jobDescriptionId());
        out.put("jobTitle", made.jobTitle());
        out.put("profile", made.profile());
        out.put("entries", made.entries());
        out.put("wording", made.wording());
        out.put("createdAt", made.createdAt());
        out.put("updatedAt", made.updatedAt());
        out.put("target", made.target());
        out.put("targetKind", made.targetKind());
        out.put("targetTitle", made.targetTitle());
        if (chosen != null) {
            out.put("fitted", chosen);
        }
        return out;
    }

    /**
     * The words of the CV's job description that the Check lists (FR-13 rule 23): a list, never a score. The screen marks which of
     * them the CV holds. No model call. Empty when the CV has no job description, or it names none of the careers data's skills or tools.
     */
    @GetMapping("/api/cv-versions/{versionId}/advert-words")
    public Map<String, Object> advertWords(@AuthenticationPrincipal Jwt token, @PathVariable long versionId) {
        long userId = ownerOf(token);
        CvVersions.Version version = versions.get(userId, versionId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobTitle", version.jobTitle());
        out.put("words", builder.advertWords(versions.jobText(userId, version)));
        return out;
    }

    /** The version, its entries as this version words them, and the notice's projects (those not marked built). */
    @GetMapping("/api/cv-versions/{versionId}")
    public Map<String, Object> version(@AuthenticationPrincipal Jwt token, @PathVariable long versionId) {
        CvVersions.Document document = versions.document(ownerOf(token), versionId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("version", document.version());
        out.put("entries", document.entries());
        out.put("notBuilt", notBuilt(document));
        return out;
    }

    @PutMapping("/api/cv-versions/{versionId}")
    public CvVersions.Version updateVersion(@AuthenticationPrincipal Jwt token, @PathVariable long versionId,
            @RequestBody CvVersions.Spec spec) {
        return versions.update(ownerOf(token), versionId, spec);
    }

    @DeleteMapping("/api/cv-versions/{versionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteVersion(@AuthenticationPrincipal Jwt token, @PathVariable long versionId) {
        versions.delete(ownerOf(token), versionId);
    }

    /** @param entryId the entry whose line is reworded, or null for the version's profile statement; @param line its index */
    public record RewriteRequest(Long entryId, Integer line) {
    }

    /** One line reworded on request (FR-13 rule 10); shown, not saved: "Use this" saves it through the version's update. */
    @PostMapping("/api/cv-versions/{versionId}/rewrite")
    public CvLineRewriter.Rewrite rewrite(@AuthenticationPrincipal Jwt token, @PathVariable long versionId,
            @RequestBody RewriteRequest body) {
        long userId = ownerOf(token);
        CvVersions.Document document = versions.document(userId, versionId);
        String jobText = versions.jobText(userId, document.version());
        // Decision 149: the career or direction the version is aimed at, as its own block, a direction saying the model wrote it
        String target = versions.target(document.version()).map(Targets.Resolved::promptBlock).orElse(null);
        if (body == null || body.entryId() == null) {
            String profile = document.version().profile();
            if (profile == null) {
                throw new FieldRejectedException("profile", "Write a profile statement first.");
            }
            return rewriter.rewrite(userId, profile, null, jobText, target);
        }
        Entry entry = document.entries().stream().filter(e -> e.id() == body.entryId()).findFirst()
                .orElseThrow(RecordEntries.NotFound::new);
        int index = body.line() == null ? -1 : body.line();
        if (index < 0 || index >= entry.lines().size()) {
            throw new FieldRejectedException("line", "Choose one of the entry's lines.");
        }
        String context = entry.kind() + ": " + entry.title() + (entry.organisation() == null ? "" : ", " + entry.organisation());
        return rewriter.rewrite(userId, entry.lines().get(index), context, jobText, target);
    }

    /**
     * Coaches the version (FR-13 rules 13 and 25): laid out with no name or contact details, then FR-05's path; returns the run's id.
     * It is coached against the job description named here (CV coaching's own form, which must be the caller's), or else the CV's own.
     */
    @PostMapping("/api/cv-versions/{versionId}/coach")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Long> coach(@AuthenticationPrincipal Jwt token, @PathVariable long versionId,
            @RequestParam(name = "careerId", required = false) String careerId,
            @RequestParam(name = "jobDescriptionId", required = false) Long jobDescriptionId) {
        long userId = ownerOf(token);
        CvVersions.Document document = versions.document(userId, versionId);
        if (jobDescriptionId != null && versions.jobText(userId, jobDescriptionId) == null) {
            throw new FieldRejectedException("jobDescriptionId", "That job description was not found.");
        }
        Long job = jobDescriptionId != null ? jobDescriptionId : document.version().jobDescriptionId();
        // the target named here, or else the career or direction the CV is aimed at while it still resolves (Decision 149): a CV whose
        // direction's profile was cleared, or whose career was retired, is coached against its job description alone
        String target = careerId != null && !careerId.isBlank() ? careerId
                : versions.target(document.version()).isPresent() ? document.version().target() : null;
        byte[] file = CvPdf.render(CvLayout.blocks(document, null));
        return Map.of("coachingRunId", runs.startFromVersion(userId, file, target, job, versionId));
    }

    /**
     * The file, made now and not kept (FR-13 rules 9 and 11). The details in the body go into the file and nowhere else.
     *
     * @param format {@code pdf} (the default) or {@code docx}
     */
    @PostMapping("/api/cv-versions/{versionId}/file")
    public ResponseEntity<byte[]> file(@AuthenticationPrincipal Jwt token, @PathVariable long versionId,
            @RequestParam(name = "format", required = false) String format, @RequestBody CvLayout.Details details) {
        CvLayout.Details checked = check(details);
        CvVersions.Document document = versions.document(ownerOf(token), versionId);
        List<CvLayout.Block> blocks = CvLayout.blocks(document, checked);
        boolean word = "docx".equals(format);
        byte[] bytes = word ? CvDocx.render(blocks) : CvPdf.render(blocks);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(word ? MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document") : MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment().filename(word ? "cv.docx" : "cv.pdf").build());
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
    }

    /** The details within their limits; the name is required. No value is echoed back in a refusal. */
    static CvLayout.Details check(CvLayout.Details details) {
        String name = details == null ? "" : RecordEntries.oneLine(details.name());
        if (name.isEmpty()) {
            throw new FieldRejectedException("name", "Type your name as it should appear on the CV.");
        }
        if (name.length() > MAX_NAME) {
            throw new FieldRejectedException("name", "At most " + MAX_NAME + " characters.");
        }
        List<String> contact = details.contact() == null ? List.of() : details.contact();
        if (contact.size() > MAX_CONTACT || contact.stream().anyMatch(c -> c != null && c.length() > MAX_DETAIL)) {
            throw new FieldRejectedException("contact", "At most " + MAX_CONTACT + " contact details of " + MAX_DETAIL
                    + " characters each.");
        }
        List<List<String>> referees = details.referees() == null ? List.of() : details.referees();
        if (referees.size() > MAX_REFEREES || referees.stream().anyMatch(r -> r != null && (r.size() > MAX_REFEREE_LINES
                || r.stream().anyMatch(l -> l != null && l.length() > MAX_DETAIL)))) {
            throw new FieldRejectedException("referees", "At most " + MAX_REFEREES + " referees of " + MAX_REFEREE_LINES
                    + " lines each.");
        }
        return new CvLayout.Details(name, contact, referees);
    }

    /** The projects of a version not marked built: what the notice at download is about (FR-13 rule 12). */
    static List<Map<String, Object>> notBuilt(CvVersions.Document document) {
        return document.entries().stream().filter(e -> "project".equals(e.kind()) && !"built".equals(e.status()))
                .map(e -> Map.<String, Object>of("id", e.id(), "title", e.title(), "status", e.status())).toList();
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
