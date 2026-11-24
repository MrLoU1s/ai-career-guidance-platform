package com.careerguidance.backend.interview;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.assistant.FixedReplies;
import com.careerguidance.backend.assistant.InputScreen;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.ServiceBusyException;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Requirement;
import com.careerguidance.backend.cvcoaching.CoachingSteps.StepFailed;
import com.careerguidance.backend.cvcoaching.JobDescriptions;
import com.careerguidance.backend.interview.InterviewExceptions.AnswerUnusable;
import com.careerguidance.backend.interview.InterviewExceptions.CareerNotSelectable;
import com.careerguidance.backend.interview.InterviewExceptions.MovedOn;
import com.careerguidance.backend.interview.InterviewExceptions.NoFormats;
import com.careerguidance.backend.interview.InterviewExceptions.NoStronger;
import com.careerguidance.backend.interview.InterviewExceptions.NotAnswering;
import com.careerguidance.backend.interview.InterviewExceptions.NotFound;
import com.careerguidance.backend.interview.InterviewExceptions.Preparing;
import com.careerguidance.backend.interview.InterviewPlanner.Career;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.llm.BudgetReachedException;
import com.careerguidance.backend.llm.ConsentRequiredException;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.record.RecordEntries;
import com.careerguidance.backend.recommendation.RecommenderRules;
import com.careerguidance.backend.recommendation.DirectionActs;
import com.careerguidance.backend.targets.Target;
import com.careerguidance.backend.targets.Targets;

import tools.jackson.databind.json.JsonMapper;

/**
 * Practice interviews, version 2 (v2 plan 6.11, I1 to I6; Decision 99): a session of its own, no longer a conversation.
 * <ol>
 * <li><b>Start</b>: for an active career (FR-06: no career, no session), with a kept job description or none. The session is stored
 * as PREPARING and its blueprint is written by a background job ({@link InterviewPlanner}): the requirements, the questions in the
 * field's formats, the points each strong answer covers, fixed before anything is asked, and what the student could draw on. A
 * closed tab loses nothing; the screen reads the session until it is READY.</li>
 * <li><b>Answers</b>, one at a time for a student (NFR-11): each gets feedback on the fixed points and the method, and at most
 * {@code max-follow-ups} follow-ups that dig into a missed point or raise the difficulty ({@link InterviewCoach}). Skip, move on and
 * end need no model. An answer that sounds like distress gets the fixed reply and no model call, and the question stays. The answer
 * names how many turns the screen had seen, so the same answer sent twice over a stalling connection is stored once.</li>
 * <li><b>The end</b>: the report, by rule from the stored feedback; the progress kept as the career's memory event; and, after it,
 * the stories the student told offered as pending memory items (memory on only).</li>
 * </ol>
 * Everything is the caller's own: another student's session is the same 404 as one that never was. Nothing of an answer, a job
 * description or a question is logged: log lines carry ids, timings and counts.
 */
public class InterviewSessions {

    private static final Logger log = LoggerFactory.getLogger(InterviewSessions.class);

    static final List<String> ACTIONS = List.of("answer", "skip", "move-on", "end");

    private final InterviewPlanner planner;
    private final InterviewCoach coach;
    private final InterviewFormats formats;
    private final JobDescriptions jobs;
    private final InputScreen screen;
    private final MemoryStore memory;
    private final GenerationGuard guard;
    private final RecommenderRules careerRules;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final ExecutorService executor;
    private final InterviewProperties limits;
    private final Clock clock;
    private RecordEntries record;

    /** The student's record (FR-13), whose projects a session may ask about; set by the wiring, null in a test that needs none. */
    public void setRecord(RecordEntries record) {
        this.record = record;
    }

    /** Resolves a direction target (Decision 149); set by the wiring; null resolves catalogue careers only, as before. */
    private Targets targets;

    public void setTargets(Targets targets) {
        this.targets = targets;
    }

    /** Counts a session for a direction in the gap log (Decision 150); null counts nothing. */
    private DirectionActs acts;

    public void setActs(DirectionActs acts) {
        this.acts = acts;
    }

    private final com.careerguidance.backend.knowledge.EmbeddingClient encoder;

    public InterviewSessions(InterviewPlanner planner, InterviewCoach coach, InterviewFormats formats, JobDescriptions jobs,
            InputScreen screen, MemoryStore memory, GenerationGuard guard, RecommenderRules careerRules, JdbcTemplate jdbc,
            JsonMapper json, ExecutorService executor, InterviewProperties limits, Clock clock,
            com.careerguidance.backend.knowledge.EmbeddingClient encoder) {
        this.encoder = encoder;
        this.planner = planner;
        this.coach = coach;
        this.formats = formats;
        this.jobs = jobs;
        this.screen = screen;
        this.memory = memory;
        this.guard = guard;
        this.careerRules = careerRules;
        this.jdbc = jdbc;
        this.json = json;
        this.executor = executor;
        this.limits = limits;
        this.clock = clock;
    }

    // ---- start and preparation ---------------------------------------------------------------------------------------------------

    /**
     * Stores the session and starts its preparation; returns its id at once.
     *
     * @param exampleKind where the student's examples will come from ({@code study}, {@code volunteering}, {@code work}); anything
     *        else means no preference (Decision 74)
     * @throws CareerNotSelectable no career, or one that is not active
     * @throws Preparing the student already has a session being prepared
     */
    public long start(long userId, String careerId, Long jobDescriptionId, String exampleKind) {
        return start(userId, careerId, jobDescriptionId, exampleKind, false);
    }

    /**
     * @param includeProjects ask about the student's own projects too (Decision 100(h); FR-13 rule 16); ignored when the record holds
     *        none
     */
    public long start(long userId, String careerId, Long jobDescriptionId, String exampleKind, boolean includeProjects) {
        Target target;
        try {
            target = Target.parse(careerId);
        } catch (Target.Invalid e) {
            throw new CareerNotSelectable();
        }
        // FR-06: no career, no session; a job description alone has no field to choose the formats by
        if (target == null || target.kind() == Target.Kind.JOB) {
            throw new CareerNotSelectable();
        }
        Career career;
        if (target.kind() == Target.Kind.DIRECTION) {
            // Decision 149: a direction profile, its formats chosen by a representative nearest career's code
            career = (targets == null ? Optional.<Targets.Resolved>empty() : targets.resolve(target))
                    .map(Targets.Resolved::interviewCareer).orElseThrow(CareerNotSelectable::new);
        } else {
            career = career(target.id()).orElseThrow(CareerNotSelectable::new);
        }
        InterviewFormats.Field field = formats.fieldOf(career.kescoCode())
                .orElseThrow(career.modelWritten() ? NoFormats::new : CareerNotSelectable::new);
        Long profileId = career.modelWritten() ? target.number() : null;
        JobDescriptions.Full job = jobDescriptionId == null ? null : jobs.open(userId, jobDescriptionId);
        String kind = exampleKind != null && List.of("study", "volunteering", "work").contains(exampleKind) ? exampleKind : null;
        Instant now = clock.instant();
        Long id;
        synchronized (this) {
            closeStale(userId);
            Integer preparing = jdbc.queryForObject("SELECT count(*) FROM interview_sessions WHERE user_id = ? AND status = 'PREPARING'",
                    Integer.class, userId);
            if (preparing != null && preparing > 0) {
                throw new Preparing();
            }
            Map<String, Object> progress = new LinkedHashMap<>();
            progress.put("stage", "requirements");
            if (kind != null) {
                progress.put("exampleKind", kind);
            }
            if (includeProjects) {
                progress.put("includeProjects", true);
            }
            id = jdbc.queryForObject("INSERT INTO interview_sessions (user_id, career_id, job_description_id, job_title, job_text, status, "
                    + "progress, created_at, updated_at, target_kind, direction_profile_id, target_title) "
                    + "VALUES (?, ?, ?, ?, ?, 'PREPARING', CAST(? AS jsonb), ?, ?, ?, ?, ?) "
                    + "RETURNING interview_session_id", Long.class, userId, career.careerId(),
                    job == null ? null : job.jobDescriptionId(), job == null ? null : job.title(), job == null ? null : job.text(),
                    json.writeValueAsString(progress), Timestamp.from(now), Timestamp.from(now), target.kind().word(), profileId,
                    career.title());
        }
        if (career.careerId() != null) {
            // remembered for later conversations, when the student's memory is on (item M3); a direction's ripple is Sprint SP's
            memory.noteCareer(userId, MemoryStore.Topic.INTERVIEW_PRACTISED, career.careerId(), "interview-session:" + id);
        }
        if (career.modelWritten() && acts != null) {
            // Decision 150: a session for a career outside the catalogue is one act on that direction, counted for the growth list
            acts.record(career.title());
        }
        long sessionId = id;
        executor.submit(() -> prepare(sessionId, userId, career, field, job, kind, includeProjects));
        return sessionId;
    }

    /** The preparation job. Never throws: a step's failure is the session's, in the student's words. */
    void prepare(long sessionId, long userId, Career career, InterviewFormats.Field field, JobDescriptions.Full job, String exampleKind) {
        prepare(sessionId, userId, career, field, job, exampleKind, false);
    }

    void prepare(long sessionId, long userId, Career career, InterviewFormats.Field field, JobDescriptions.Full job, String exampleKind,
            boolean includeProjects) {
        long started = System.nanoTime();
        String jobText = job == null ? null : job.text();
        try {
            List<Requirement> requirements = planner.requirements(userId, career, jobText);
            stage(sessionId, "questions");
            List<Map<String, Object>> blueprint = planner.blueprint(userId, career, field, requirements, jobText, exampleKind);
            if (includeProjects && record != null) {
                // FR-13 rule 16: a question on each of up to two of the student's projects, worded by rule, its points fixed below;
                // the plan leaves room for them, so the points of at most max-questions are asked for (Decision 158, B3)
                List<RecordEntries.Entry> projects = record.projects(userId);
                blueprint = planner.leavingRoomFor(blueprint, Math.min(InterviewPlanner.MAX_PROJECTS, projects.size()));
                blueprint = InterviewPlanner.withProjects(blueprint, projects, requirements, field);
            } else {
                blueprint = planner.leavingRoomFor(blueprint, 0);
            }
            stage(sessionId, "points");
            InterviewPlanner.Points points = planner.points(userId, career, requirements, blueprint, jobText,
                    job == null ? null : job.title());
            List<Map<String, Object>> questions = new ArrayList<>(points.questions());
            try {
                planner.drawOn(userId, questions, latestCv(userId));
            } catch (RuntimeException e) {
                // what to draw on helps; a session without it is still a session
                log.warn("Interview session {}: what to draw on was not found ({})", sessionId, e.getClass().getSimpleName());
            }
            for (Map<String, Object> q : questions) {
                InterviewFormats.Format format = field.format((String) q.get("format")).orElseThrow();
                q.put("formatName", format.name());
                q.put("method", format.method());
                q.put("formatSources", format.sources().stream().map(formats::source).flatMap(Optional::stream)
                        .map(s -> Map.of("title", s.title(), "publisher", s.publisher(), "url", s.url())).toList());
            }
            Map<String, Object> plan = new LinkedHashMap<>();
            plan.put("from", jobText != null ? "job" : career.modelWritten() ? "direction" : "career");
            plan.put("field", Map.of("code", field.code(), "name", field.name()));
            plan.put("formatsVersion", formats.version());
            plan.put("requirements", requirements.stream().map(InterviewSessions::requirementView).toList());
            plan.put("questions", questions);
            plan.put("sources", points.sources());
            Map<String, Object> progress = new LinkedHashMap<>();
            progress.put("current", 0);
            progress.put("followUps", 0);
            jdbc.update("UPDATE interview_sessions SET status = 'READY', plan = CAST(? AS jsonb), progress = progress || CAST(? AS jsonb), "
                    + "updated_at = ? WHERE interview_session_id = ? AND status = 'PREPARING'", json.writeValueAsString(plan),
                    json.writeValueAsString(progress), Timestamp.from(clock.instant()), sessionId);
            log.info("Interview session {} prepared in {} ms: {} requirements, {} questions", sessionId,
                    (System.nanoTime() - started) / 1_000_000, requirements.size(), questions.size());
        } catch (RuntimeException e) {
            fail(sessionId, failure(e));
            log.info("Interview session {} could not be prepared: {}", sessionId, e.getClass().getSimpleName());
        }
    }

    private static String failure(RuntimeException e) {
        if (e instanceof StepFailed) {
            return e.getMessage();
        }
        if (e instanceof BudgetReachedException) {
            return "Today's limit for the assistant has been reached. Start the practice again tomorrow.";
        }
        if (e instanceof ConsentRequiredException) {
            return "Agree to the current consent statement to use interview practice.";
        }
        if (e instanceof ServiceBusyException) {
            return "The platform is busy. Start the practice again in a few minutes.";
        }
        if (e instanceof ModelUnavailableException || e instanceof KnowledgeBaseUnavailableException) {
            return "This practice could not be prepared right now. Start it again later.";
        }
        return "This practice could not be prepared right now. Start it again later.";
    }

    private void stage(long sessionId, String stage) {
        jdbc.update("UPDATE interview_sessions SET progress = progress || jsonb_build_object('stage', ?::text), updated_at = ? "
                + "WHERE interview_session_id = ?", stage, Timestamp.from(clock.instant()), sessionId);
    }

    private void fail(long sessionId, String message) {
        jdbc.update("UPDATE interview_sessions SET status = 'FAILED', progress = progress || jsonb_build_object('failure', ?::text), "
                + "updated_at = ? WHERE interview_session_id = ? AND status = 'PREPARING'", message, Timestamp.from(clock.instant()),
                sessionId);
    }

    /** The CV of the student's latest coaching run, which the stories step and nothing else reads; null if they have none. */
    private String latestCv(long userId) {
        return jdbc.queryForList("SELECT cv_text FROM coaching_runs WHERE user_id = ? ORDER BY created_at DESC, coaching_run_id DESC "
                + "LIMIT 1", String.class, userId).stream().findFirst().orElse(null);
    }

    // ---- answering -----------------------------------------------------------------------------------------------------------

    /**
     * One move by the student: an answer, a skip, moving on from a follow-up, or ending the session.
     *
     * @param seen how many turns the student's screen had shown; a different number means the session has moved on
     */
    public Map<String, Object> act(long userId, long sessionId, int seen, String action, String text) {
        String move = action == null ? "answer" : action.strip().toLowerCase(java.util.Locale.ROOT);
        if (!ACTIONS.contains(move)) {
            throw new AnswerUnusable("That is not something a practice session can do.");
        }
        return guard.forStudent(userId, () -> {
            Session s = load(userId, sessionId);
            if (!"READY".equals(s.status)) {
                throw new NotAnswering();
            }
            if (seen != s.turns.size()) {
                throw new MovedOn();
            }
            int current = number(s.progress.get("current"));
            Map<String, Object> question = s.questions().get(current);
            @SuppressWarnings("unchecked")
            Map<String, Object> followUp = (Map<String, Object>) s.progress.get("followUp");
            Map<String, Object> turn = new LinkedHashMap<>();
            turn.put("n", s.turns.size() + 1);
            turn.put("question", question.get("id"));
            if (followUp != null) {
                turn.put("followUp", followUp.get("text"));
            }
            switch (move) {
                case "end" -> {
                    finish(s, userId);
                    return view(s);
                }
                case "skip" -> {
                    turn.put("kind", "skip");
                    s.turns.add(turn);
                    advance(s, userId);
                }
                case "move-on" -> {
                    if (followUp == null) {
                        throw new NotAnswering();
                    }
                    turn.put("kind", "moved-on");
                    s.turns.add(turn);
                    advance(s, userId);
                }
                default -> answer(s, userId, question, followUp, turn, text);
            }
            save(s);
            return view(s);
        });
    }

    private void answer(Session s, long userId, Map<String, Object> question, Map<String, Object> followUp, Map<String, Object> turn,
            String text) {
        String said = text == null ? "" : text.strip();
        if (said.isEmpty()) {
            throw AnswerUnusable.empty();
        }
        if (said.length() > limits.maxAnswerChars()) {
            throw AnswerUnusable.tooLong(said.length(), limits.maxAnswerChars());
        }
        turn.put("text", said);
        // Distress is answered by the fixed message with no model call, and the question stays (v2 plan M-K4)
        if (screen.screen(said).distress()) {
            turn.put("kind", "distress");
            turn.put("reply", FixedReplies.DISTRESS);
            s.turns.add(turn);
            return;
        }
        String qid = (String) question.get("id");
        List<String> earlier = new ArrayList<>();
        Set<String> covered = new LinkedHashSet<>();
        for (Map<String, Object> t : s.turns) {
            if (qid.equals(t.get("question")) && "answer".equals(t.get("kind"))) {
                earlier.add((String) t.get("text"));
                covered.addAll(coveredIds(t));
            }
        }
        InterviewFormats.Format format = formats.format((String) question.get("format")).orElse(null);
        InterviewCoach.Feedback feedback = coach.feedback(userId, question, format, said, earlier, covered,
                followUp == null ? null : (String) followUp.get("text"));
        Map<String, Map<String, Object>> points = pointsById(question);
        Map<String, Object> shown = new LinkedHashMap<>();
        shown.put("covered", feedback.covered().stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>(c);
            m.put("text", points.get((String) c.get("point")).get("text"));
            return m;
        }).toList());
        shown.put("missed", feedback.missed().stream().map(id -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("point", id);
            m.put("text", points.get(id).get("text"));
            m.put("sources", points.get(id).get("sources"));
            return m;
        }).toList());
        if (!covered.isEmpty()) {
            shown.put("coveredBefore", covered.stream().map(id -> Map.of("point", id, "text", points.get(id).get("text"))).toList());
        }
        InterviewMethods method = InterviewMethods.of((String) question.get("method"));
        shown.put("method", Map.of("label", method.label(), "parts", method.partsFor(format), "note", feedback.method()));
        shown.put("strong", feedback.strong());
        // the fixed example of a method, once a session, clearly labelled as a fictional candidate's
        if (method.example() != null && s.turns.stream().noneMatch(t -> t.get("feedback") instanceof Map<?, ?> f
                && f.get("illustration") instanceof Map<?, ?> i && method.label().equals(i.get("method")))) {
            shown.put("illustration", Map.of("method", method.label(), "text", method.example()));
        }
        if (feedback.wordingDropped()) {
            shown.put("wordingDropped", true);
        }
        turn.put("kind", "answer");
        turn.put("feedback", shown);
        s.turns.add(turn);

        // I4: whether a follow-up is asked, and what kind, is the code's: at most max-follow-ups after a question, digging into the
        // first point still missed, or, once, a harder question when none is
        int asked = number(s.progress.get("followUps"));
        boolean harderAsked = s.turns.stream().anyMatch(t -> qid.equals(t.get("question")) && t.get("followUpOffered") instanceof Map<?, ?> f
                && "harder".equals(f.get("kind")));
        Map<String, Object> next = null;
        if (asked < limits.maxFollowUps() && !feedback.followUp().isEmpty()) {
            if (!feedback.missed().isEmpty()) {
                next = new LinkedHashMap<>(Map.of("kind", "dig", "text", feedback.followUp(), "point", feedback.missed().get(0)));
            } else if (!harderAsked) {
                next = new LinkedHashMap<>(Map.of("kind", "harder", "text", feedback.followUp()));
            }
        }
        if (next != null) {
            turn.put("followUpOffered", next);
            s.progress.put("followUp", next);
            s.progress.put("followUps", asked + 1);
        } else {
            advance(s, userId);
        }
    }

    private void advance(Session s, long userId) {
        int next = number(s.progress.get("current")) + 1;
        s.progress.remove("followUp");
        s.progress.put("followUps", 0);
        if (next >= s.questions().size()) {
            finish(s, userId);
        } else {
            s.progress.put("current", next);
        }
    }

    // ---- the end: the report, progress and stories (I5, I6) -------------------------------------------------------------------

    private void finish(Session s, long userId) {
        s.status = "FINISHED";
        s.progress.remove("followUp");
        s.report = report(s);
        save(s);
        // I6: progress across sessions, kept as the career's memory event (memory on only)
        @SuppressWarnings("unchecked")
        List<String> toWorkOn = (List<String>) s.report.get("toWorkOn");
        String content = "Practised an interview for " + s.careerTitle + ": answered " + s.report.get("answered") + " of "
                + s.questions().size() + " questions" + (toWorkOn.isEmpty() ? "" : "; to work on: " + String.join("; ", toWorkOn));
        if (s.careerId != null) {
            memory.noteProgress(userId, MemoryStore.Topic.INTERVIEW_PRACTISED, s.careerId, content, "interview-session:" + s.id);
        }
        // I5: the stories the student told, offered for keeping; after the session, so ending it waits for nothing
        List<String> answers = new ArrayList<>();
        for (Map<String, Object> t : s.turns) {
            Map<String, Object> q = s.question((String) t.get("question"));
            if ("answer".equals(t.get("kind")) && q != null && "behavioural".equals(q.get("type"))) {
                answers.add((String) t.get("text"));
            }
        }
        if (!answers.isEmpty() && memory.enabled(userId)) {
            long id = s.id;
            executor.submit(() -> offerStories(id, userId, answers));
        }
    }

    void offerStories(long sessionId, long userId, List<String> answers) {
        try {
            // Decision 138: at most the three strongest, and none that says the same as a story the student already has (kept or
            // waiting), compared with the local encoder; no model call for the comparison
            List<String> existing = jdbc.queryForList("SELECT content FROM student_facts WHERE user_id = ? AND kind = 'STORY'",
                    String.class, userId);
            List<String> stories = StorySuggestions.choose(coach.stories(userId, answers), existing, encoder, StorySuggestions.SAME);
            int offered = memory.suggest(userId, stories.stream().map(story -> new MemoryStore.Suggestion(Memory.Proposal.ADD,
                    Memory.Kind.STORY, story, null)).toList(), "interview-session:" + sessionId);
            jdbc.update("UPDATE interview_sessions SET report = report || jsonb_build_object('storiesOffered', ?::int) "
                    + "WHERE interview_session_id = ? AND user_id = ?", offered, sessionId, userId);
        } catch (RuntimeException e) {
            log.info("Interview session {}: no stories offered ({})", sessionId, e.getClass().getSimpleName());
        }
    }

    /** I6's report, by rule from what is stored: per question, what was covered and what was missed, with no score. */
    Map<String, Object> report(Session s) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<String> practised = new LinkedHashSet<>();
        Set<String> toWorkOn = new LinkedHashSet<>();
        int answered = 0;
        Map<String, String> requirementText = new LinkedHashMap<>();
        for (Map<String, Object> r : s.list(s.plan.get("requirements"))) {
            requirementText.put((String) r.get("id"), (String) r.get("text"));
        }
        for (Map<String, Object> q : s.questions()) {
            String qid = (String) q.get("id");
            List<Map<String, Object>> mine = s.turns.stream().filter(t -> qid.equals(t.get("question"))).toList();
            boolean wasAnswered = mine.stream().anyMatch(t -> "answer".equals(t.get("kind")));
            boolean asked = !mine.isEmpty();
            Set<String> covered = new LinkedHashSet<>();
            Map<String, Object> quotes = new LinkedHashMap<>();
            String strong = "";
            for (Map<String, Object> t : mine) {
                if (t.get("feedback") instanceof Map<?, ?> f) {
                    for (Object c : (List<?>) f.get("covered")) {
                        Map<?, ?> m = (Map<?, ?>) c;
                        covered.add((String) m.get("point"));
                        quotes.putIfAbsent((String) m.get("point"), m.get("quote"));
                    }
                    if (f.get("strong") instanceof String said && !said.isBlank()) {
                        strong = said;
                    }
                }
            }
            List<Map<String, Object>> coveredRows = new ArrayList<>();
            List<Map<String, Object>> missedRows = new ArrayList<>();
            for (Map<String, Object> p : s.list(q.get("points"))) {
                String pid = (String) p.get("id");
                if (covered.contains(pid)) {
                    coveredRows.add(Map.of("point", pid, "text", p.get("text"), "quote", quotes.get(pid)));
                } else {
                    missedRows.add(Map.of("point", pid, "text", p.get("text"), "sources", p.get("sources")));
                }
            }
            String requirement = requirementText.get((String) q.get("requirement"));
            if (wasAnswered) {
                answered++;
                if (requirement != null) {
                    practised.add(requirement);
                    if (!missedRows.isEmpty()) {
                        toWorkOn.add(requirement);
                    }
                }
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("question", qid);
            row.put("text", q.get("text"));
            row.put("formatName", q.get("formatName"));
            row.put("requirement", requirement);
            row.put("answered", wasAnswered);
            row.put("asked", asked);
            row.put("followUps", mine.stream().filter(t -> t.get("followUp") != null && "answer".equals(t.get("kind"))).count());
            if (wasAnswered) {
                row.put("covered", coveredRows);
                row.put("missed", missedRows);
                row.put("strong", strong);
            }
            rows.add(row);
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("questions", rows);
        report.put("answered", answered);
        report.put("practised", List.copyOf(practised));
        report.put("toWorkOn", List.copyOf(toWorkOn));
        return report;
    }

    // ---- a stronger version ------------------------------------------------------------------------------------------------------

    /** "Show me a stronger version" of one of the student's answers, once an answer (Decision 83(e); M-31). */
    public Map<String, Object> stronger(long userId, long sessionId, int n) {
        return guard.forStudent(userId, () -> {
            Session s = load(userId, sessionId);
            if (n < 1 || n > s.turns.size()) {
                throw new NoStronger();
            }
            Map<String, Object> turn = s.turns.get(n - 1);
            String said = (String) turn.get("text");
            if (!"answer".equals(turn.get("kind")) || turn.containsKey("stronger") || !StrongerVersion.eligible(said)) {
                throw new NoStronger();
            }
            Map<String, Object> question = s.question((String) turn.get("question"));
            InterviewFormats.Format format = formats.format((String) question.get("format")).orElse(null);
            String asked = turn.get("followUp") instanceof String f ? f : (String) question.get("text");
            Optional<InterviewCoach.Stronger> written = coach.stronger(userId, asked, format, said, s.careerTitle);
            turn.put("stronger", written.<Map<String, Object>>map(t -> t.beyond()
                    ? Map.of("heading", StrongerVersion.HEADING_BEYOND, "text", t.text(), "beyond", true, "notice", StrongerVersion.NOTICE)
                    : Map.of("heading", StrongerVersion.HEADING, "text", t.text(), "beyond", false))
                    .orElseGet(() -> Map.of("refused", StrongerVersion.FAILED)));
            save(s);
            return view(s);
        });
    }

    // ---- reading -------------------------------------------------------------------------------------------------------------

    /** The session as the student's screen shows it. The points of a question are never shown before it is answered. */
    public Map<String, Object> open(long userId, long sessionId) {
        closeStale(userId);
        return view(load(userId, sessionId));
    }

    Map<String, Object> view(Session s) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("interviewSessionId", s.id);
        v.put("createdAt", s.createdAt);
        v.put("status", s.status);
        v.put("career", careerView(s.careerId, s.careerTitle, s.targetKind, s.profileId));
        v.put("jobTitle", s.jobTitle);
        v.put("maxAnswerChars", limits.maxAnswerChars());
        if ("PREPARING".equals(s.status)) {
            v.put("stage", s.progress.getOrDefault("stage", "requirements"));
            return v;
        }
        if ("FAILED".equals(s.status)) {
            v.put("failure", s.progress.getOrDefault("failure", "This practice could not be prepared. Start it again."));
            return v;
        }
        v.put("field", s.plan.get("field"));
        v.put("from", s.plan.get("from"));
        List<Map<String, Object>> questions = s.questions();
        int current = "FINISHED".equals(s.status) ? questions.size() : number(s.progress.get("current"));
        Map<String, String> requirementText = new LinkedHashMap<>();
        Map<String, Object> requirementQuote = new LinkedHashMap<>();
        for (Map<String, Object> r : s.list(s.plan.get("requirements"))) {
            requirementText.put((String) r.get("id"), (String) r.get("text"));
            if (r.get("quote") != null) {
                requirementQuote.put((String) r.get("id"), r.get("quote"));
            }
        }
        List<Map<String, Object>> shown = new ArrayList<>();
        for (int i = 0; i < questions.size() && i <= current; i++) {
            Map<String, Object> q = questions.get(i);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", q.get("id"));
            out.put("number", i + 1);
            out.put("text", q.get("text"));
            out.put("type", q.get("type"));
            out.put("formatName", q.get("formatName"));
            out.put("formatSources", q.get("formatSources"));
            if (q.get("project") instanceof Map<?, ?> project) {
                // the screen names the project and says when it is not marked built (FR-13 rule 16)
                out.put("project", Map.of("title", project.get("title"), "status", project.get("status")));
            }
            if (q.get("requirement") != null) {
                out.put("requirement", requirementText.get((String) q.get("requirement")));
                out.put("requirementQuote", requirementQuote.get((String) q.get("requirement")));
            }
            if (i == current && q.get("drawOn") != null) {
                out.put("drawOn", q.get("drawOn"));
            }
            shown.add(out);
        }
        v.put("questions", shown);
        v.put("planned", questions.size());
        v.put("turns", s.turns.stream().map(t -> {
            Map<String, Object> out = new LinkedHashMap<>(t);
            out.put("canStrengthen", "answer".equals(t.get("kind")) && !t.containsKey("stronger")
                    && StrongerVersion.eligible((String) t.get("text")) && !"FAILED".equals(s.status));
            return out;
        }).toList());
        v.put("sources", s.plan.get("sources"));
        if ("READY".equals(s.status)) {
            Map<String, Object> now = new LinkedHashMap<>();
            now.put("question", questions.get(current).get("id"));
            if (s.progress.get("followUp") instanceof Map<?, ?> f) {
                now.put("followUp", Map.of("kind", f.get("kind"), "text", f.get("text")));
            }
            v.put("current", now);
        }
        if (s.report != null) {
            v.put("report", s.report);
        }
        return v;
    }

    /**
     * A session that could not be prepared is not a past session: it has no turn to read back (FR-06: the turns, stored in order), and
     * the student was told so when it failed. It stays in the database for usage and deletion (Decision 158, B3).
     */
    static List<Map<String, Object>> withoutFailed(List<Map<String, Object>> sessions) {
        return sessions.stream().filter(s -> !"FAILED".equals(s.get("status"))).toList();
    }

    /** The caller's sessions, newest first, and their sessions from version 1, which can still be read. */
    public Map<String, Object> list(long userId) {
        closeStale(userId);
        List<Map<String, Object>> sessions = jdbc.query("SELECT s.interview_session_id, s.created_at, s.status, s.career_id, "
                + "COALESCE(c.title, s.target_title), s.job_title, jsonb_array_length(COALESCE(s.plan->'questions', '[]'::jsonb)) AS planned, "
                + "(SELECT count(DISTINCT t->>'question') FROM jsonb_array_elements(s.turns) t WHERE t->>'kind' = 'answer') AS answered, "
                + "s.target_kind, s.direction_profile_id "
                + "FROM interview_sessions s LEFT JOIN career_records c ON c.career_id = s.career_id WHERE s.user_id = ? "
                + "ORDER BY s.created_at DESC, s.interview_session_id DESC", (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("interviewSessionId", rs.getLong(1));
                    m.put("createdAt", rs.getTimestamp(2).toInstant());
                    m.put("status", rs.getString(3));
                    long profile = rs.getLong(10);
                    m.put("career", careerView(rs.getString(4), rs.getString(5), rs.getString(9), rs.wasNull() ? null : profile));
                    m.put("jobTitle", rs.getString(6));
                    m.put("planned", rs.getInt(7));
                    m.put("answered", rs.getInt(8));
                    return m;
                }, userId);
        sessions = withoutFailed(sessions);
        List<Map<String, Object>> earlier = jdbc.query("SELECT v.conversation_id, v.started_at, c.title FROM conversations v "
                + "LEFT JOIN career_records c ON c.career_id = v.career_id WHERE v.user_id = ? AND v.kind = 'INTERVIEW' "
                + "ORDER BY v.started_at DESC, v.conversation_id DESC", (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("conversationId", rs.getLong(1));
                    m.put("startedAt", rs.getTimestamp(2).toInstant());
                    m.put("careerTitle", rs.getString(3));
                    return m;
                }, userId);
        return Map.of("sessions", sessions, "earlier", earlier);
    }

    /**
     * I6's progress across sessions, by rule from the finished sessions' reports: the requirements practised, and those that came
     * back with points missed in two sessions or more. Counts of sessions only; no score.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> progress(long userId) {
        // the direction a session was for, when it was for one (Decision 150): a requirement the model wrote for a direction is said so
        List<String[]> reports = jdbc.query("SELECT CAST(report AS text), CASE WHEN target_kind = 'direction' THEN target_title END "
                + "FROM interview_sessions WHERE user_id = ? AND report IS NOT NULL ORDER BY created_at, interview_session_id",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, userId);
        Map<String, Integer> practised = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Integer> missed = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Set<String>> practisedFor = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Set<String>> missedFor = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String[] row : reports) {
            Map<String, Object> report = json.readValue(row[0], Map.class);
            for (Object r : (List<Object>) report.getOrDefault("practised", List.of())) {
                practised.merge((String) r, 1, Integer::sum);
                if (row[1] != null) {
                    practisedFor.computeIfAbsent((String) r, k -> new LinkedHashSet<>()).add(row[1]);
                }
            }
            for (Object r : (List<Object>) report.getOrDefault("toWorkOn", List.of())) {
                missed.merge((String) r, 1, Integer::sum);
                if (row[1] != null) {
                    missedFor.computeIfAbsent((String) r, k -> new LinkedHashSet<>()).add(row[1]);
                }
            }
        }
        List<Map<String, Object>> done = practised.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue()).map(e -> progressItem(e, practisedFor)).toList();
        List<Map<String, Object>> returning = missed.entrySet().stream().filter(e -> e.getValue() >= 2)
                .sorted((a, b) -> b.getValue() - a.getValue()).map(e -> progressItem(e, missedFor)).toList();
        return Map.of("sessions", reports.size(), "practised", done, "returning", returning);
    }

    /** A requirement and its count of sessions, with the directions the sessions were for when any were (Decision 150). */
    private static Map<String, Object> progressItem(Map.Entry<String, Integer> e, Map<String, Set<String>> directions) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("requirement", e.getKey());
        item.put("sessions", e.getValue());
        Set<String> titles = directions.get(e.getKey());
        if (titles != null && !titles.isEmpty()) {
            item.put("directions", List.copyOf(titles));
        }
        return item;
    }

    // ---- storage -------------------------------------------------------------------------------------------------------------

    /** One session as stored, with its JSON read into plain maps and lists. */
    static final class Session {
        long id;
        String careerId;
        String careerTitle;
        /** {@code career} or {@code direction} (Decision 149) */
        String targetKind;
        Long profileId;
        String jobTitle;
        String status;
        Instant createdAt;
        Map<String, Object> plan;
        Map<String, Object> progress;
        List<Map<String, Object>> turns;
        Map<String, Object> report;

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list(Object value) {
            return value instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
        }

        List<Map<String, Object>> questions() {
            return list(plan.get("questions"));
        }

        Map<String, Object> question(String id) {
            return questions().stream().filter(q -> q.get("id").equals(id)).findFirst().orElse(null);
        }
    }

    @SuppressWarnings("unchecked")
    private Session load(long userId, long sessionId) {
        return jdbc.query("SELECT s.interview_session_id, s.career_id, COALESCE(c.title, s.target_title), s.job_title, s.status, "
                + "s.created_at, CAST(s.plan AS text), CAST(s.progress AS text), CAST(s.turns AS text), CAST(s.report AS text), "
                + "s.target_kind, s.direction_profile_id FROM interview_sessions s LEFT JOIN career_records c "
                + "ON c.career_id = s.career_id WHERE s.interview_session_id = ? AND s.user_id = ?", (rs, i) -> {
                    Session s = new Session();
                    s.id = rs.getLong(1);
                    s.careerId = rs.getString(2);
                    s.careerTitle = rs.getString(3);
                    s.jobTitle = rs.getString(4);
                    s.status = rs.getString(5);
                    s.createdAt = rs.getTimestamp(6).toInstant();
                    s.plan = json.readValue(rs.getString(7), LinkedHashMap.class);
                    s.progress = json.readValue(rs.getString(8), LinkedHashMap.class);
                    s.turns = new ArrayList<>(json.readValue(rs.getString(9), List.class));
                    s.report = rs.getString(10) == null ? null : json.readValue(rs.getString(10), LinkedHashMap.class);
                    s.targetKind = rs.getString(11);
                    long profile = rs.getLong(12);
                    s.profileId = rs.wasNull() ? null : profile;
                    return s;
                }, sessionId, userId).stream().findFirst().orElseThrow(NotFound::new);
    }

    private void save(Session s) {
        jdbc.update("UPDATE interview_sessions SET status = ?, progress = CAST(? AS jsonb), turns = CAST(? AS jsonb), "
                + "report = CAST(? AS jsonb), updated_at = ? WHERE interview_session_id = ?", s.status,
                json.writeValueAsString(s.progress), json.writeValueAsString(s.turns),
                s.report == null ? null : json.writeValueAsString(s.report), Timestamp.from(clock.instant()), s.id);
    }

    /** At start-up no preparation is running, so every session still PREPARING was interrupted by the restart: it is failed. */
    void closeInterrupted() {
        int closed = jdbc.update("UPDATE interview_sessions SET status = 'FAILED', progress = progress || "
                + "jsonb_build_object('failure', ?::text) WHERE status = 'PREPARING'", INTERRUPTED);
        if (closed > 0) {
            log.info("Closed {} interview session(s) interrupted by a restart", closed);
        }
    }

    static final String INTERRUPTED = "The preparation of this practice was interrupted. Start the practice again.";

    /** A session still PREPARING long after its last change was interrupted. */
    void closeStale(long userId) {
        jdbc.update("UPDATE interview_sessions SET status = 'FAILED', progress = progress || jsonb_build_object('failure', ?::text) "
                + "WHERE status = 'PREPARING' AND updated_at < ? AND user_id = ?", INTERRUPTED,
                Timestamp.from(clock.instant().minus(limits.staleAfter())), userId);
    }

    /**
     * What a session is for, as its views carry it (Decision 149): the career's id (null for a direction), the title, the kind
     * ({@code career} or {@code direction}, so the transcript tags a direction as model-written) and the prefixed target to practise
     * for again (null when a direction's profile was cleared).
     */
    static Map<String, Object> careerView(String careerId, String title, String kind, Long profileId) {
        boolean direction = Target.Kind.DIRECTION.word().equals(kind);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("careerId", careerId);
        m.put("title", title);
        m.put("kind", direction ? Target.Kind.DIRECTION.word() : Target.Kind.CAREER.word());
        m.put("target", direction ? (profileId == null ? null : Target.direction(profileId).value())
                : careerId == null ? null : Target.career(careerId).value());
        return m;
    }

    private Optional<Career> career(String careerId) {
        return jdbc.query("SELECT career_id, title, kesco_code, description, required_skills, knowledge, tools, activities "
                + "FROM career_records WHERE career_id = ? AND status = 'active'", (rs, i) -> new Career(rs.getString(1),
                        rs.getString(2), rs.getString(3), rs.getString(4), split(rs.getString(5)), split(rs.getString(6)),
                        split(rs.getString(7)), split(rs.getString(8))), careerId).stream().findFirst();
    }

    private List<String> split(String value) {
        return value == null ? List.of() : Arrays.stream(value.split(Pattern.quote(careerRules.skillSeparator()), -1))
                .map(String::strip).filter(t -> !t.isEmpty()).toList();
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

    private static Set<String> coveredIds(Map<String, Object> turn) {
        Set<String> ids = new HashSet<>();
        if (turn.get("feedback") instanceof Map<?, ?> f && f.get("covered") instanceof List<?> covered) {
            covered.forEach(c -> ids.add((String) ((Map<?, ?>) c).get("point")));
        }
        return ids;
    }

    private static Map<String, Map<String, Object>> pointsById(Map<String, Object> question) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (question.get("points") instanceof List<?> points) {
            for (Object p : points) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) p;
                out.put((String) m.get("id"), m);
            }
        }
        return out;
    }

    private static int number(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }
}
