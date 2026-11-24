package com.careerguidance.backend.cvcoaching;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.ServiceBusyException;
import com.careerguidance.backend.cvcoaching.CoachingExceptions.CareerNotSelectable;
import com.careerguidance.backend.cvcoaching.CoachingExceptions.NoTarget;
import com.careerguidance.backend.cvcoaching.CoachingExceptions.NotFound;
import com.careerguidance.backend.cvcoaching.CoachingExceptions.RunInProgress;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Career;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Requirement;
import com.careerguidance.backend.cvcoaching.CoachingSteps.StepFailed;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.llm.BudgetReachedException;
import com.careerguidance.backend.llm.ConsentRequiredException;
import com.careerguidance.backend.llm.OutboundRedactor;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.recommendation.CareerExplanations;
import com.careerguidance.backend.recommendation.RecommenderRules;
import com.careerguidance.backend.record.RecordEntries;
import com.careerguidance.backend.recommendation.DirectionActs;
import com.careerguidance.backend.targets.Target;
import com.careerguidance.backend.targets.Targets;

import tools.jackson.databind.json.JsonMapper;

/**
 * CV coaching as a background job (v2 plan 6.11, C6; Decision 98). Starting a run reads the CV in memory, stores its text and the
 * target, and returns at once; the steps then run on a thread of their own, and each part is stored the moment it is ready, with
 * its status. A closed tab or a stalled connection loses nothing: the student's screen reads the run again and shows what is done.
 * Cloudflare's 100-second limit no longer touches coaching, because no request waits for the model.
 *
 * <p>One run at a time for a student; each model call takes its place in the platform's shared places and queue (NFR-11) and is
 * charged to the student's budget. A run interrupted by a restart is closed as failed, keeping the parts it stored. Everything is
 * the caller's own: another student's run is the same 404 as one that never was. Nothing of the CV, the job description or the parts
 * is logged: log lines carry timings, counts and part names.
 */
public class CoachingRuns {

    private static final Logger log = LoggerFactory.getLogger(CoachingRuns.class);

    /** The parts, in the order the job writes them. */
    static final List<String> PARTS = List.of("analysis", "screening", "requirements", "evidence", "projects", "rewrites",
            "strongCv");

    private final CoachingSteps steps;
    private final CvText reader;
    private final JobDescriptions jobs;
    private final CareerExplanations careerGap;
    private final RecommenderRules careerRules;
    private final MemoryStore memory;
    private final StudentProfileRepository profiles;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final ExecutorService executor;
    private final CoachingProperties limits;
    private final Clock clock;
    private final RecordEntries record;
    /** Resolves a direction target (Decision 149); null resolves catalogue careers only, as before. */
    private Targets targets;

    public CoachingRuns(CoachingSteps steps, CvText reader, JobDescriptions jobs, CareerExplanations careerGap,
            RecommenderRules careerRules, MemoryStore memory, StudentProfileRepository profiles, JdbcTemplate jdbc, JsonMapper json,
            ExecutorService executor, CoachingProperties limits, Clock clock) {
        this(steps, reader, jobs, careerGap, careerRules, memory, profiles, jdbc, json, executor, limits, clock, null);
    }

    /** @param record the student's record (FR-13), read into the project step; null reads none */
    public CoachingRuns(CoachingSteps steps, CvText reader, JobDescriptions jobs, CareerExplanations careerGap,
            RecommenderRules careerRules, MemoryStore memory, StudentProfileRepository profiles, JdbcTemplate jdbc, JsonMapper json,
            ExecutorService executor, CoachingProperties limits, Clock clock, RecordEntries record) {
        this.record = record;
        this.steps = steps;
        this.reader = reader;
        this.jobs = jobs;
        this.careerGap = careerGap;
        this.careerRules = careerRules;
        this.memory = memory;
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.json = json;
        this.executor = executor;
        this.limits = limits;
        this.clock = clock;
    }

    public void setTargets(Targets targets) {
        this.targets = targets;
    }

    /** Counts a run for a direction in the gap log (Decision 150); null counts nothing. */
    private DirectionActs acts;

    public void setActs(DirectionActs acts) {
        this.acts = acts;
    }

    /**
     * Reads the CV, stores the run and starts its job; returns the run's id at once.
     *
     * @param careerId the target (Decision 149): {@code career:C001} or a bare career id, {@code direction:12}, or {@code job:5}
     * @throws NoTarget neither a career nor a job description was given
     * @throws RunInProgress the student already has a run going
     */
    public long start(long userId, byte[] file, String careerId, Long jobDescriptionId) {
        return start(userId, file, careerId, jobDescriptionId, null);
    }

    /**
     * Coaches a CV the platform laid out from the student's record (FR-13 rule 13): the file has no name or contact details, so the
     * analysis does not look for them and says why; the run records the version it came from.
     */
    public long startFromVersion(long userId, byte[] file, String careerId, Long jobDescriptionId, long cvVersionId) {
        return start(userId, file, careerId, jobDescriptionId, cvVersionId);
    }

    private long start(long userId, byte[] file, String careerId, Long jobDescriptionId, Long cvVersionId) {
        Target target;
        try {
            target = Target.parse(careerId);
        } catch (Target.Invalid e) {
            throw new CareerNotSelectable();
        }
        if (target != null && target.kind() == Target.Kind.JOB) {
            // a job description sent as the target is the job description, unless one is named beside it
            jobDescriptionId = jobDescriptionId != null ? jobDescriptionId : target.number();
            target = null;
        }
        if (target == null && jobDescriptionId == null) {
            throw new NoTarget();
        }
        String text = reader.extract(file);
        Career career = target == null ? null : career(target);
        String kind = career == null ? Target.Kind.JOB.word() : target.kind().word();
        Long profileId = career != null && career.modelWritten() ? target.number() : null;
        JobDescriptions.Full job = jobDescriptionId == null ? null : jobs.open(userId, jobDescriptionId);
        Instant now = clock.instant();
        Map<String, Object> parts = new LinkedHashMap<>();
        // What the CV shows is read by rule at once (Decision 75): it needs no model.
        parts.put("analysis", done(Map.of("analysis", CvAnalysis.analyse(text, cvVersionId != null))));
        // How screening software may read the file (Decision 100(f)): by rule, from the file while it is in memory; the file is not kept.
        try {
            parts.put("screening", done(ScreeningRead.read(file, text, limits.maxBytes().toBytes())));
        } catch (RuntimeException e) {
            log.warn("Coaching: the screening read failed with {}", e.getClass().getSimpleName());
            parts.put("screening", failed("This part could not be read from your file. The other parts are not affected."));
        }
        Long id;
        synchronized (this) {
            closeStale(userId);
            Integer running = jdbc.queryForObject("SELECT count(*) FROM coaching_runs WHERE user_id = ? AND status = 'RUNNING'",
                    Integer.class, userId);
            if (running != null && running > 0) {
                throw new RunInProgress();
            }
            id = jdbc.queryForObject("INSERT INTO coaching_runs (user_id, career_id, job_description_id, job_title, job_text, cv_text, "
                    + "status, parts, created_at, updated_at, cv_version_id, target_kind, direction_profile_id, target_title) "
                    + "VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', CAST(? AS jsonb), ?, ?, ?, ?, ?, ?) "
                    + "RETURNING coaching_run_id", Long.class, userId, career == null ? null : career.careerId(),
                    job == null ? null : job.jobDescriptionId(), job == null ? null : job.title(), job == null ? null : job.text(),
                    text, json.writeValueAsString(parts), Timestamp.from(now), Timestamp.from(now), cvVersionId, kind, profileId,
                    career == null ? null : career.title());
        }
        if (career != null && career.careerId() != null) {
            // remembered for later conversations, when the student's memory is on (item M3)
            memory.noteCareer(userId, MemoryStore.Topic.CV_REVIEWED, career.careerId(), "coaching-run:" + id);
        }
        if (career != null && career.modelWritten() && acts != null) {
            // Decision 150: a run for a career outside the catalogue is one act on that direction, counted for the catalogue's growth list
            acts.record(career.title());
        }
        long runId = id;
        executor.submit(() -> run(runId, userId, text, career, job));
        return runId;
    }

    /** The job: each step in turn, each part stored as it is ready. Never throws; a step's failure is that part's status. */
    void run(long runId, long userId, String cvText, Career career, JobDescriptions.Full job) {
        long started = System.nanoTime();
        // What leaves the server has its contact lines masked (v2 plan 6.3); every quote is checked against the text sent.
        String sent = OutboundRedactor.redactCv(cvText);
        String jobText = job == null ? null : job.text();
        List<Requirement> requirements = null;
        List<Map<String, Object>> evidence = null;
        try {
            requirements = attempt(runId, "requirements", () -> {
                List<Requirement> found = jobText != null ? steps.requirementsFromJob(userId, jobText)
                        : CoachingSteps.requirementsFromCareerWork(career);
                Map<String, Object> part = new LinkedHashMap<>();
                // "direction": the requirements are a direction profile's, written by the model (Decision 149), and the screen says so
                part.put("from", jobText != null ? "job" : career.modelWritten() ? "direction" : "career");
                part.put("items", found.stream().map(CoachingRuns::requirementView).toList());
                return new Result<>(found, part);
            });
            if (requirements != null) {
                List<Requirement> reqs = requirements;
                evidence = attempt(runId, "evidence", () -> {
                    List<Map<String, Object>> found = steps.evidence(userId, sent, reqs);
                    return new Result<>(found, Map.of("items", found));
                });
            } else {
                store(runId, "evidence", failed("This part needs the requirements, which could not be read."));
            }
            if (evidence != null) {
                List<Requirement> gaps = gaps(requirements, evidence);
                // a qualification or a licence is a route to plan, not a gap a project closes (Decision 158, A1)
                List<Requirement> routes = requirements.stream().filter(CoachingSteps::noProjectFor).toList();
                List<Requirement> reqs = requirements;
                List<Map<String, Object>> ev = evidence;
                attempt(runId, "projects", () -> {
                    List<Map<String, Object>> found = steps.projects(userId, gaps, routes, jobText, student(userId, sent, ev));
                    Map<String, Object> part = new LinkedHashMap<>();
                    part.put("items", found);
                    if (career != null && career.careerId() != null) {
                        // the career-level gap: 4B's "What it would take" rule, so the two never disagree (C4); a catalogue career's only
                        part.put("careerGap", Map.of("career", career.title(), "skills", careerGap.skillsNotShownFor(userId,
                                career.careerId())));
                    }
                    return new Result<>(found, part);
                });
                attempt(runId, "rewrites", () -> {
                    CoachingSteps.Rewrites found = steps.rewrites(userId, sent, reqs, ev);
                    return new Result<>(found, Map.of("items", found.kept()));
                });
            } else {
                store(runId, "projects", failed("This part needs the evidence, which could not be found."));
                store(runId, "rewrites", failed("This part needs the evidence, which could not be found."));
            }
            attempt(runId, "strongCv", () -> {
                Map<String, Object> part = steps.strongCv(userId, career, job == null ? null : job.title());
                return new Result<>(part, part);
            });
        } catch (RuntimeException e) {
            log.warn("Coaching run {} stopped: {}", runId, e.getClass().getSimpleName());
        } finally {
            jdbc.update("UPDATE coaching_runs SET status = CASE WHEN status = 'RUNNING' THEN 'DONE' ELSE status END, updated_at = ? "
                    + "WHERE coaching_run_id = ?", Timestamp.from(clock.instant()), runId);
            log.info("Coaching run {} finished in {} ms: {} requirements, {} judged", runId, (System.nanoTime() - started) / 1_000_000,
                    requirements == null ? 0 : requirements.size(), evidence == null ? 0 : evidence.size());
        }
    }

    /** What a step returns: the value the next steps use, and the part as stored. */
    record Result<T>(T value, Map<String, Object> part) {
    }

    interface Step<T> {
        Result<T> run();
    }

    /** Runs one step, storing it as running, then done or failed with the student's words; returns its value, or null. */
    private <T> T attempt(long runId, String name, Step<T> step) {
        store(runId, name, Map.of("status", "running"));
        long started = System.nanoTime();
        try {
            Result<T> result = step.run();
            store(runId, name, done(result.part()));
            log.info("Coaching run {}: {} in {} ms", runId, name, (System.nanoTime() - started) / 1_000_000);
            return result.value();
        } catch (StepFailed e) {
            store(runId, name, failed(e.getMessage()));
        } catch (BudgetReachedException e) {
            store(runId, name, failed("Today's limit for the assistant has been reached. Run the coaching again tomorrow."));
        } catch (ConsentRequiredException e) {
            store(runId, name, failed("Agree to the current consent statement to use coaching."));
        } catch (ServiceBusyException e) {
            store(runId, name, failed("The platform is busy. Run the coaching again in a few minutes."));
        } catch (ModelUnavailableException | KnowledgeBaseUnavailableException e) {
            store(runId, name, failed("This part could not be produced right now. Run the coaching again later."));
        } catch (RuntimeException e) {
            log.warn("Coaching run {}: {} failed with {}", runId, name, e.getClass().getSimpleName());
            store(runId, name, failed("This part could not be produced right now. Run the coaching again later."));
        }
        return null;
    }

    /** The gaps a project is written for: missing then partly shown, required before preferred, at most maxProjects. */
    List<Requirement> gaps(List<Requirement> requirements, List<Map<String, Object>> evidence) {
        Map<String, String> status = new LinkedHashMap<>();
        evidence.forEach(e -> status.put((String) e.get("requirement"), (String) e.get("status")));
        List<Requirement> gaps = new ArrayList<>(requirements.stream().filter(r -> !"shown".equals(status.get(r.id())))
                .filter(r -> !CoachingSteps.noProjectFor(r)).toList());
        gaps.sort((a, b) -> {
            int need = Boolean.compare("preferred".equals(a.need()), "preferred".equals(b.need()));
            if (need != 0) {
                return need;
            }
            return Boolean.compare("partly".equals(status.get(a.id())), "partly".equals(status.get(b.id())));
        });
        return gaps.subList(0, Math.min(limits.maxProjects(), gaps.size()));
    }

    /**
     * What the project step knows of the student (Decision 100(d)): the profile's programme, modules and declared skills, and the
     * CV's lines as sent (masked): first those the evidence quoted, then the longer lines, at most {@link CoachingSteps#MAX_STUDENT_LINES}.
     */
    CoachingSteps.Student student(long userId, String sentCv, List<Map<String, Object>> evidence) {
        StudentProfile profile = profiles.findByUserId(userId).orElse(null);
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> e : evidence) {
            if (!"missing".equals(e.get("status")) && e.get("quotes") instanceof List<?> quotes) {
                quotes.forEach(q -> {
                    if (!lines.contains(q.toString())) {
                        lines.add(q.toString());
                    }
                });
            }
        }
        for (String line : sentCv.split("\n")) {
            String l = line.strip();
            if (lines.size() >= CoachingSteps.MAX_STUDENT_LINES) {
                break;
            }
            if (CvText.words(l) >= 6 && !l.contains("removed]") && !lines.contains(l)) {
                lines.add(l);
            }
        }
        // FR-13 rule 15: the student's record, one line an entry, neutralised, so a project can build on what they entered there
        List<String> entries = record == null ? List.of() : record.forPrompt(userId, CoachingSteps.MAX_RECORD_LINES);
        if (profile == null) {
            return new CoachingSteps.Student(null, List.of(), List.copyOf(profiles.skillsOf(userId)), List.copyOf(lines), entries);
        }
        String programme = profile.getCourseHistory() == null ? null : profile.getCourseHistory().programme();
        List<String> courses = profile.getCourseHistory() == null || profile.getCourseHistory().courses() == null ? List.of()
                : profile.getCourseHistory().courses();
        return new CoachingSteps.Student(programme, courses, List.copyOf(profiles.skillsOf(userId)), List.copyOf(lines), entries);
    }

    static Map<String, Object> requirementView(Requirement r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id());
        m.put("text", r.text());
        m.put("kind", r.kind());
        m.put("need", r.need());
        m.put("quote", r.quote());
        return m;
    }

    private static Map<String, Object> done(Map<String, Object> content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "done");
        m.putAll(content);
        return m;
    }

    private static Map<String, Object> failed(String message) {
        return Map.of("status", "failed", "message", message);
    }

    private void store(long runId, String part, Map<String, Object> value) {
        jdbc.update("UPDATE coaching_runs SET parts = parts || jsonb_build_object(?::text, CAST(? AS jsonb)), updated_at = ? "
                + "WHERE coaching_run_id = ?", part, json.writeValueAsString(value), Timestamp.from(clock.instant()), runId);
    }

    // ---- reading -----------------------------------------------------------------------------------------------------------

    public List<CoachingRunView.Summary> list(long userId) {
        closeStale(userId);
        return jdbc.query("SELECT r.coaching_run_id, r.created_at, r.status, r.career_id, COALESCE(c.title, r.target_title), r.job_title, "
                + "r.target_kind, r.direction_profile_id FROM coaching_runs r LEFT JOIN career_records c ON c.career_id = r.career_id "
                + "WHERE r.user_id = ? ORDER BY r.created_at DESC, r.coaching_run_id DESC",
                (rs, i) -> new CoachingRunView.Summary(rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3),
                        careerView(rs.getString(4), rs.getString(5), rs.getString(7), rs.getLong(8)), rs.getString(6)), userId);
    }

    /**
     * What a run was coached against, as its view carries it: a catalogue career or a direction (with its kind, so the screen tags a
     * direction as model-written), or null for a job description alone.
     */
    static CoachingRunView.Career careerView(String careerId, String title, String kind, long profileId) {
        if (Target.Kind.DIRECTION.word().equals(kind)) {
            return new CoachingRunView.Career(null, title, kind, profileId == 0 ? null : Target.direction(profileId).value());
        }
        return careerId == null ? null : new CoachingRunView.Career(careerId, title, Target.Kind.CAREER.word(),
                Target.career(careerId).value());
    }

    @SuppressWarnings("unchecked")
    public CoachingRunView open(long userId, long runId) {
        closeStale(userId);
        return jdbc.query("SELECT r.coaching_run_id, r.created_at, r.status, r.career_id, COALESCE(c.title, r.target_title), r.job_title, "
                + "CAST(r.parts AS text), r.target_kind, r.direction_profile_id FROM coaching_runs r LEFT JOIN career_records c "
                + "ON c.career_id = r.career_id WHERE r.coaching_run_id = ? AND r.user_id = ?", (rs, i) -> {
                    Map<String, Object> stored = json.readValue(rs.getString(7), Map.class);
                    Map<String, Object> parts = new LinkedHashMap<>();
                    boolean running = "RUNNING".equals(rs.getString(3));
                    for (String name : PARTS) {
                        Object part = stored.get(name);
                        // a run from before a part existed (the screening read came with Sprint 7A) shows it as absent, not failed
                        parts.put(name, part != null ? part : Map.of("status", running ? "pending" : "screening".equals(name) ? "absent"
                                : "failed"));
                    }
                    return new CoachingRunView(rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3),
                            careerView(rs.getString(4), rs.getString(5), rs.getString(8), rs.getLong(9)), rs.getString(6), parts);
                }, runId, userId).stream().findFirst().orElseThrow(NotFound::new);
    }

    /** At start-up no job is running, so every run still RUNNING was interrupted by the restart: closed, keeping its parts. */
    void closeInterrupted() {
        int closed = jdbc.update("UPDATE coaching_runs SET status = 'FAILED' WHERE status = 'RUNNING'");
        if (closed > 0) {
            log.info("Closed {} coaching run(s) interrupted by a restart", closed);
        }
    }

    /** A run still RUNNING long after its last part was stored was interrupted: it is closed, keeping its parts. */
    void closeStale(Long userId) {
        Timestamp before = Timestamp.from(clock.instant().minus(limits.staleAfter()));
        if (userId == null) {
            int closed = jdbc.update("UPDATE coaching_runs SET status = 'FAILED' WHERE status = 'RUNNING' AND updated_at < ?", before);
            if (closed > 0) {
                log.info("Closed {} coaching run(s) interrupted by a restart", closed);
            }
        } else {
            jdbc.update("UPDATE coaching_runs SET status = 'FAILED' WHERE status = 'RUNNING' AND updated_at < ? AND user_id = ?",
                    before, userId);
        }
    }

    /** The career or direction a target names, as coaching reads it; a direction is resolved only once the targets are attached. */
    private Career career(Target target) {
        if (target.kind() == Target.Kind.DIRECTION) {
            if (targets == null) {
                throw new CareerNotSelectable();
            }
            return targets.resolve(target).map(Targets.Resolved::coachingCareer).orElseThrow(CareerNotSelectable::new);
        }
        return career(target.id());
    }

    private Career career(String careerId) {
        return jdbc.query("SELECT career_id, title, required_skills, knowledge, tools, activities, entry_routes FROM career_records "
                + "WHERE career_id = ? AND status = 'active'", (rs, i) -> new Career(rs.getString(1), rs.getString(2),
                        split(rs.getString(3)), split(rs.getString(4)), split(rs.getString(5)), split(rs.getString(6)))
                        .withEntryRoute(rs.getString(7)), careerId)
                .stream().findFirst().orElseThrow(CareerNotSelectable::new);
    }

    private List<String> split(String value) {
        return value == null ? List.of() : Arrays.stream(value.split(Pattern.quote(careerRules.skillSeparator()), -1))
                .map(String::strip).filter(s -> !s.isEmpty()).toList();
    }
}
