package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.cvcoaching.CoachingChecks;
import com.careerguidance.backend.cvcoaching.CoachingProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

import tools.jackson.databind.json.JsonMapper;

/**
 * A conversation about one of the student's own coaching runs (item G4; v2 plan 6.11), begun from "Discuss this coaching". The run
 * is read afresh at every turn, for the token's student only, and put in the prompt as data: its requirements, what the CV shows of
 * each, the projects and the rewrites. The student can ask "What should I work on first?" or "How do I show what my CV does not show
 * yet?" and is answered from the run and the CV-guidance passages.
 *
 * <p>The assistant never writes new lines for the student's CV: the run's own rewrites are the only ones, checked for added facts
 * when they were made (C5). The prompt says so, and two tests run on every answer, each with its own fixed sentence: a reply that
 * puts words in quotation marks that the CV does not contain is replaced by {@link #WRITES_CV}, and one that uses the wording
 * coaching may not use (a score, a rating, a hiring chance) by {@link #WORDING}. Version 1 also took out a "[review]" the small model
 * wrote as if it were a citation (Decision 69(a)); that step is gone with the small model (M-34). The passages are the most similar
 * of the CV-guidance documents, whatever the similarity.
 */
@Component
public class CvCoachingFlow implements Flow {

    static final String NAME = "cv-coaching";
    static final String GOAL = "coaching-run:";
    static final int PASSAGES = 5;
    private static final int PART = 220;
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop discussing my coaching");

    static final String STOP = "Stop discussing my coaching";
    static final String FIRST = "What should I work on first?";
    static final String MISSING = "How do I show what my CV does not show yet?";
    static final String STOPPED = "No problem. Ask me anything else about careers, or open your coaching again whenever you like.";
    static final String GONE = "I can't find that coaching any more, so I can't discuss it. You can run new coaching from the CV "
            + "Coaching screen.";
    static final String WRITES_CV = "I can explain the coaching and show you how to bring out what the job asks for, but I don't write "
            + "new lines for your CV: the rewrites in your coaching are the ones checked against your own words. Tell me which part "
            + "you would like explained.";
    /** Decision 69(a): a reply that fails only the wording test (a score, a rating, a hiring chance) wrote no line of the CV. */
    static final String WORDING = "I can't put that in terms of marks or chances. Ask me about any part of your coaching, and I "
            + "will explain it.";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final RetrievalService retrieval;
    private final FlowWriter guidance;
    private final CoachingProperties coaching;
    private final RetrievalRules rules;

    public CvCoachingFlow(JdbcTemplate jdbc, JsonMapper json, RetrievalService retrieval, FlowWriter guidance,
            CoachingProperties coaching, RetrievalRules rules) {
        this.jdbc = jdbc;
        this.json = json;
        this.retrieval = retrieval;
        this.guidance = guidance;
        this.coaching = coaching;
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** One of the caller's runs with the career and job it was coached against, the CV text and its stored parts. */
    record Found(long id, String careerId, String careerTitle, String jobTitle, String cv, Map<String, Object> parts) {
    }

    @SuppressWarnings("unchecked")
    Found find(long userId, long runId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT r.coaching_run_id, r.career_id, "
                + "COALESCE(c.title, r.target_title) AS title, r.job_title, r.cv_text, CAST(r.parts AS text) AS parts FROM coaching_runs r LEFT JOIN career_records c ON c.career_id = r.career_id "
                + "WHERE r.coaching_run_id = ? AND r.user_id = ?", runId, userId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        return new Found(runId, (String) row.get("career_id"), (String) row.get("title"), (String) row.get("job_title"),
                (String) row.get("cv_text"), json.readValue((String) row.get("parts"), Map.class));
    }

    /**
     * The first message of a conversation about a coaching run.
     *
     * @throws ConversationNotFoundException when the run is not the caller's own, so another student's run is a 404
     */
    public Reply begin(long userId, Long runId) {
        Found found = runId == null ? null : find(userId, runId);
        if (found == null) {
            throw new ConversationNotFoundException();
        }
        String about = found.jobTitle() != null ? " for " + found.jobTitle()
                : found.careerTitle() != null ? " for " + found.careerTitle() : "";
        String text = "I have your CV coaching" + about + " open. Ask me what to work on first, how to show what your CV does not "
                + "show yet, or about any project or rewrite in it. I explain and point to guidance; I don't write new lines for your CV.";
        ConversationState state = ConversationState.empty().inFlow(NAME, null, GOAL + runId);
        if (found.careerId() != null) {
            state = new ConversationState(found.careerId(), List.of(), GOAL + runId, NAME, null, null);
        }
        return fixed(text, choices(FIRST, MISSING, STOP), state);
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
        if (STOP_WORDS.contains(said)) {
            return fixed(STOPPED, List.of(), turn.state().leaveFlow());
        }
        Found found = runOf(turn);
        if (found == null) {
            return fixed(GONE, List.of(), turn.state().leaveFlow());
        }
        Retrieval passages = nearest(turn.searchVectors().get(0));
        Reply reply = guidance.coach(turn, passages, block(found));
        // Two different failures, two different sentences (Decision 69(a)): a student is not told "I don't write lines for
        // your CV" when nothing was written.
        if (CoachingChecks.putsNewWordsInQuotes(reply.text(), found.cv() + "\n" + rewritesOf(found))) {
            return replaced(WRITES_CV, turn, "rewrite_dropped");
        }
        if (CoachingChecks.usesBannedWording(reply.text())) {
            return replaced(WORDING, turn, "wording_dropped");
        }
        List<Map<String, Object>> buttons = new ArrayList<>(choices(FIRST, MISSING, STOP));
        return reply.withMeta(Map.of("flow", NAME, "actions", buttons));
    }

    private Reply replaced(String sentence, TurnContext turn, String note) {
        return fixed(sentence, choices(FIRST, MISSING, STOP), turn.state()).withMeta(Map.of(note, true));
    }

    private Found runOf(TurnContext turn) {
        String goal = turn.state().goal();
        if (goal == null || !goal.startsWith(GOAL)) {
            return null;
        }
        try {
            return find(turn.userId(), Long.parseLong(goal.substring(GOAL.length())));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The most similar passages of the CV guidance coaching is grounded in, ranked from 1, whatever their similarity. */
    private Retrieval nearest(float[] vector) {
        List<RetrievedPassage> all = retrieval.passagesOfDocuments(coaching.guidanceDocuments(), null, vector);
        List<RetrievedPassage> best = all.stream().sorted(Comparator.comparingDouble(RetrievedPassage::similarity).reversed())
                .limit(PASSAGES).toList();
        List<RetrievedPassage> ranked = new ArrayList<>();
        for (int i = 0; i < best.size(); i++) {
            RetrievedPassage p = best.get(i);
            ranked.add(new RetrievedPassage(p.passageKey(), p.documentId(), p.documentTitle(), p.text(), i + 1, p.similarity()));
        }
        return new Retrieval(ranked, retrieval.kbVersion());
    }

    /** The run's rewrites, which the answer may quote: the student was shown them, with what each adds (Decision 100(e)). */
    private static String rewritesOf(Found found) {
        StringBuilder text = new StringBuilder();
        for (Map<String, Object> w : items(found.parts().get("rewrites"))) {
            text.append(w.get("rewrite")).append('\n');
        }
        return text.toString();
    }

    /**
     * The run as the prompt shows it: what it was coached against, each requirement with what the CV shows of it, and the
     * projects' and rewrites' titles. It is the student's own text and the model's, so it is cleaned of anything that could close
     * the block or pass as a marker, and each part is cut to a length.
     */
    static String block(Found found) {
        StringBuilder text = new StringBuilder();
        if (found.jobTitle() != null) {
            text.append("Job: ").append(scrub(found.jobTitle())).append(".\n");
        }
        if (found.careerTitle() != null) {
            text.append("Career: ").append(scrub(found.careerTitle())).append(".\n");
        }
        Map<String, String> status = new LinkedHashMap<>();
        for (Map<String, Object> e : items(found.parts().get("evidence"))) {
            status.put(String.valueOf(e.get("requirement")), String.valueOf(e.get("status")));
        }
        List<Map<String, Object>> requirements = items(found.parts().get("requirements"));
        if (!requirements.isEmpty()) {
            text.append("Requirements and what the CV shows:\n");
            for (Map<String, Object> r : requirements) {
                String shown = switch (status.getOrDefault(String.valueOf(r.get("id")), "")) {
                    case "shown" -> "shown";
                    case "partly" -> "partly shown";
                    case "missing" -> "not shown yet";
                    default -> "not judged";
                };
                text.append("- ").append(scrub(String.valueOf(r.get("text")))).append(": ").append(shown).append('\n');
            }
        }
        for (Map<String, Object> p : items(found.parts().get("projects"))) {
            text.append("Suggested project: ").append(scrub(String.valueOf(p.get("title")))).append('\n');
        }
        for (Map<String, Object> w : items(found.parts().get("rewrites"))) {
            text.append("Rewrite of the student's line \"").append(scrub(String.valueOf(w.get("original"))))
                    .append("\": \"").append(scrub(String.valueOf(w.get("rewrite")))).append("\"\n");
        }
        return text.toString().strip();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Object part) {
        if (part instanceof Map<?, ?> map && map.get("items") instanceof List<?> list) {
            return list.stream().filter(Map.class::isInstance).map(m -> (Map<String, Object>) m).toList();
        }
        return List.of();
    }

    /** No brackets, braces, angle brackets, backticks or control characters, one line, cut to a length. */
    static String scrub(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replaceAll("[\\p{Cntrl}\\[\\]{}<>`]", " ").replaceAll("\\s+", " ").strip();
        return text.length() > PART ? text.substring(0, PART).strip() + "…" : text;
    }

    private static List<Map<String, Object>> choices(String... words) {
        List<Map<String, Object>> buttons = new ArrayList<>();
        for (String word : words) {
            buttons.add(NextStep.say(word).toMap());
        }
        return buttons;
    }

    private Reply fixed(String text, List<Map<String, Object>> actions, ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        meta.put("actions", actions);
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
