package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.AnswerUnavailableException;
import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.cvreview.CvFeedback;
import com.careerguidance.backend.cvreview.CvReviewChecks;
import com.careerguidance.backend.cvreview.CvReviewProperties;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

import tools.jackson.databind.json.JsonMapper;

/**
 * CV coaching (item G4): a conversation about one of the student's own CV reviews, begun from "Discuss this review" (item J4).
 * The review is read afresh at every turn, for the token's student only, and put in the prompt as data; the student can ask
 * "Explain this suggestion" or "How do I show this skill?" and is answered from the review and the CV-guidance passages.
 *
 * <p>FR-05's non-output holds: the assistant never writes the student's CV. The prompt says so (Decision 69(a)), and the
 * review's own two tests run on every answer, each with its own fixed sentence: a reply that puts words in quotation marks that
 * the CV does not contain is replaced by {@link #WRITES_CV}, and one that uses the wording a review may not use (a score, a rating,
 * a hiring chance) by {@link #WORDING}. A {@code [review]} or {@code [/review]} the model writes as if it were a citation is
 * taken out before the checks and the storage, and counted in {@code meta.review_tags_removed}. The passages are the most similar
 * of the CV-guidance documents the CV review is grounded in, whatever the similarity: a question about a review is not one the
 * retrieval threshold should judge.
 */
@Component
public class CvCoachingFlow implements Flow {

    static final String NAME = "cv-coaching";
    static final String GOAL = "cv-review:";
    static final int PASSAGES = 5;
    private static final int PART = 220;
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop discussing my review");

    static final String STOP = "Stop discussing my review";
    static final String FIRST = "What should I fix first?";
    static final String MISSING = "How do I show the skills the review did not find?";
    static final String STOPPED = "No problem. Ask me anything else about careers, or open your review again whenever you like.";
    static final String GONE = "I can't find that review any more, so I can't discuss it. You can run a new review from the CV Review screen.";
    static final String WRITES_CV = "I can explain a suggestion and show you how to bring out a skill, but I don't write lines for your "
            + "CV. Tell me which suggestion you would like explained, and I will explain it.";
    /** Decision 69(a): a reply that fails only the wording test (a score, a rating, a hiring chance) wrote no line of the CV. */
    static final String WORDING = "I can't put that in terms of marks or chances. Ask me about any suggestion in your review, and I "
            + "will explain it.";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final RetrievalService retrieval;
    private final GuidanceFlow guidance;
    private final CvReviewProperties review;
    private final RetrievalRules rules;

    public CvCoachingFlow(JdbcTemplate jdbc, JsonMapper json, RetrievalService retrieval, GuidanceFlow guidance,
            CvReviewProperties review, RetrievalRules rules) {
        this.jdbc = jdbc;
        this.json = json;
        this.retrieval = retrieval;
        this.guidance = guidance;
        this.review = review;
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** One of the caller's reviews with the career it was run against and the CV text it was written from. */
    record Found(long id, String careerId, String careerTitle, String cv, CvFeedback.Stored feedback) {
    }

    Found find(long userId, long reviewId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT r.cv_review_id, r.career_id, c.title, r.submitted_cv, "
                + "CAST(r.structured_feedback AS text) AS feedback FROM cv_reviews r LEFT JOIN career_records c "
                + "ON c.career_id = r.career_id WHERE r.cv_review_id = ? AND r.user_id = ?", reviewId, userId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        return new Found(reviewId, (String) row.get("career_id"), (String) row.get("title"), (String) row.get("submitted_cv"),
                json.readValue((String) row.get("feedback"), CvFeedback.Stored.class));
    }

    /**
     * The first message of a conversation about a review.
     *
     * @throws ConversationNotFoundException when the review is not the caller's own, so another student's review is a 404
     */
    public Reply begin(long userId, Long reviewId) {
        Found found = reviewId == null ? null : find(userId, reviewId);
        if (found == null) {
            throw new ConversationNotFoundException();
        }
        String about = found.careerTitle() == null ? "" : " for " + found.careerTitle();
        String text = "I have your CV review" + about + " open. Ask me to explain any suggestion in it, or how to show a skill it "
                + "did not find. I can explain and point to guidance, but I will not write lines for your CV.";
        ConversationState state = ConversationState.empty().inFlow(NAME, null, GOAL + reviewId);
        if (found.careerId() != null) {
            state = new ConversationState(found.careerId(), List.of(), GOAL + reviewId, NAME, null, null);
        }
        return fixed(text, choices(FIRST, MISSING, STOP), state);
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
        if (STOP_WORDS.contains(said)) {
            return fixed(STOPPED, List.of(), turn.state().leaveFlow());
        }
        Found found = reviewOf(turn);
        if (found == null) {
            return fixed(GONE, List.of(), turn.state().leaveFlow());
        }
        Retrieval passages = nearest(turn.searchVectors().get(0));
        Reply reply = guidance.coach(turn, passages, block(found));
        // The model writes "[review]" after a sentence as if it were a citation, even when told not to (Decision 69(a)); the
        // words "your review suggests" are what the student should see, so the tag is taken out before the checks and the storage.
        Tidied tidied = removeReviewTags(reply.text());
        if (tidied.removed() > 0) {
            if (tidied.text().codePoints().noneMatch(Character::isLetter)) {
                throw new AnswerUnavailableException("the model's answer was only a review tag");
            }
            reply = reply.withText(tidied.text()).withMeta(Map.of("review_tags_removed", tidied.removed()));
        }
        // Two different failures, two different sentences (Decision 69(a)): a student is not told "I don't write lines for
        // your CV" when nothing was written.
        if (CvReviewChecks.putsNewWordsInQuotes(reply.text(), found.cv())) {
            return replaced(WRITES_CV, turn, "rewrite_dropped", tidied.removed());
        }
        if (CvReviewChecks.usesBannedWording(reply.text())) {
            return replaced(WORDING, turn, "wording_dropped", tidied.removed());
        }
        List<Map<String, Object>> buttons = new ArrayList<>(choices(FIRST, MISSING, STOP));
        return reply.withMeta(Map.of("flow", NAME, "actions", buttons));
    }

    private Reply replaced(String sentence, TurnContext turn, String note, int tagsRemoved) {
        Map<String, Object> notes = new LinkedHashMap<>();
        notes.put(note, true);
        if (tagsRemoved > 0) {
            notes.put("review_tags_removed", tagsRemoved);
        }
        return fixed(sentence, choices(FIRST, MISSING, STOP), turn.state()).withMeta(notes);
    }

    private static final Pattern REVIEW_TAG = Pattern.compile("\\[\\s*/?\\s*review\\s*]", Pattern.CASE_INSENSITIVE);

    /** An answer with its review tags taken out, and how many there were. */
    record Tidied(String text, int removed) {
    }

    /**
     * Takes {@code [review]} and {@code [/review]} out of an answer, in any case and with spaces inside the brackets, and tidies the
     * space left behind as {@code AnswerCheck} does for an unknown marker: the space before the tag goes where only punctuation or a
     * space follows it.
     */
    static Tidied removeReviewTags(String text) {
        Matcher tag = REVIEW_TAG.matcher(text);
        StringBuilder out = new StringBuilder();
        int copied = 0;
        int removed = 0;
        while (tag.find()) {
            out.append(text, copied, tag.start());
            copied = tag.end();
            removed++;
            char after = copied < text.length() ? text.charAt(copied) : '\n';
            if (Character.isWhitespace(after) || ".,;:!?)".indexOf(after) >= 0) {
                int end = out.length();
                while (end > 0 && (out.charAt(end - 1) == ' ' || out.charAt(end - 1) == '\t')) {
                    end--;
                }
                out.setLength(end);
            }
        }
        out.append(text, copied, text.length());
        return new Tidied(removed == 0 ? text : out.toString().strip(), removed);
    }

    private Found reviewOf(TurnContext turn) {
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

    /** The most similar passages of the CV guidance the review is grounded in, ranked from 1, whatever their similarity. */
    private Retrieval nearest(float[] vector) {
        List<RetrievedPassage> all = retrieval.passagesOfDocuments(review.guidanceDocuments(), null, vector);
        List<RetrievedPassage> best = all.stream().sorted(Comparator.comparingDouble(RetrievedPassage::similarity).reversed())
                .limit(PASSAGES).toList();
        List<RetrievedPassage> ranked = new ArrayList<>();
        for (int i = 0; i < best.size(); i++) {
            RetrievedPassage p = best.get(i);
            ranked.add(new RetrievedPassage(p.passageKey(), p.documentId(), p.documentTitle(), p.text(), i + 1, p.similarity()));
        }
        return new Retrieval(ranked, retrieval.kbVersion());
    }

    /**
     * The review as the prompt shows it: the career, each panel's suggestions (the section, the student's own line and what to
     * change) and which of the career's skills the review found shown. It is the student's own text and the model's, so it is
     * cleaned of anything that could close the block or pass as a marker, and each part is cut to a length.
     */
    static String block(Found found) {
        StringBuilder text = new StringBuilder();
        text.append(found.careerTitle() == null ? "No career was chosen for this review." : "Career: " + scrub(found.careerTitle()) + ".")
                .append('\n');
        panel(text, "Content", found.feedback().content());
        panel(text, "Structure", found.feedback().structure());
        panel(text, "Presentation", found.feedback().presentation());
        if (found.feedback().relevance() != null && !found.feedback().relevance().isEmpty()) {
            text.append("Skills of the career: ");
            List<String> skills = new ArrayList<>();
            for (CvFeedback.SkillEvidence skill : found.feedback().relevance()) {
                skills.add(scrub(skill.skill()) + (skill.shown() ? " (clearly shown)" : " (not clearly shown)"));
            }
            text.append(String.join("; ", skills)).append('.');
        }
        return text.toString().strip();
    }

    private static void panel(StringBuilder text, String name, List<CvFeedback.Suggestion> suggestions) {
        if (suggestions == null || suggestions.isEmpty()) {
            return;
        }
        text.append(name).append(" suggestions:\n");
        for (int i = 0; i < suggestions.size(); i++) {
            CvFeedback.Suggestion s = suggestions.get(i);
            text.append(i + 1).append(". ").append(scrub(s.section())).append(": ").append(scrub(s.change()));
            if (s.quote() != null && !s.quote().isBlank()) {
                text.append(" (the student's line: \"").append(scrub(s.quote())).append("\")");
            }
            text.append('\n');
        }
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
