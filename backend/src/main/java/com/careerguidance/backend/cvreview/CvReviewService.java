package com.careerguidance.backend.cvreview;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.MessageView.RetrievedFrom;
import com.careerguidance.backend.cvreview.CvFeedback.Stored;
import com.careerguidance.backend.cvreview.CvFeedback.TargetCareer;
import com.careerguidance.backend.cvreview.CvReviewExceptions.CareerNotSelectable;
import com.careerguidance.backend.cvreview.CvReviewExceptions.NotFound;
import com.careerguidance.backend.cvreview.CvReviewExceptions.Unavailable;
import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.llm.LlmCall;
import com.careerguidance.backend.llm.LlmUse;
import com.careerguidance.backend.llm.OutboundRedactor;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.recommendation.RecommenderRules;

/**
 * FR-05 / UC-05: a student's CV read in memory and reviewed in one bounded model call, grounded in the knowledge base's
 * CV-preparation material and the chosen career's profile (specification Part 2; Decision 58).
 *
 * <p>The file is a byte array for the length of this call and is never stored, written or logged. Only the extracted
 * text and the feedback are kept. Nothing of the CV, the feedback or the career choice is logged: log lines carry
 * timings and counts.
 */
public class CvReviewService {

    private static final Logger log = LoggerFactory.getLogger(CvReviewService.class);

    private final CvText reader;
    private final CvReviewPrompt prompt;
    private final CvReviewChecks checks;
    private final CvReviewModel model;
    private final GenerationGuard guard;
    private final EmbeddingClient embeddings;
    private final RetrievalService retrieval;
    private final DocumentRegister register;
    private final RecommenderRules careerRules;
    private final CvReviewRepository reviews;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final List<String> guidanceDocuments;
    private final MemoryStore memory;

    public CvReviewService(CvText reader, CvReviewPrompt prompt, CvReviewChecks checks, CvReviewModel model,
            GenerationGuard guard, EmbeddingClient embeddings, RetrievalService retrieval, DocumentRegister register,
            RecommenderRules careerRules, CvReviewRepository reviews, JdbcTemplate jdbc, TransactionTemplate tx,
            Clock clock, List<String> guidanceDocuments, MemoryStore memory) {
        this.reader = reader;
        this.prompt = prompt;
        this.checks = checks;
        this.model = model;
        this.guard = guard;
        this.embeddings = embeddings;
        this.retrieval = retrieval;
        this.register = register;
        this.careerRules = careerRules;
        this.reviews = reviews;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.guidanceDocuments = List.copyOf(guidanceDocuments);
        this.memory = memory;
    }

    /**
     * The whole review is the student's one request in flight (NFR-11, Decision 58 R2(d)): a chat question or a second
     * review while it runs is refused. The model call queues in the one guard like a chat answer. On any failure nothing
     * is stored and nothing is retried (G-e point 6).
     */
    public CvReviewView review(long userId, byte[] file, String careerId) {
        return guard.forStudent(userId, () -> {
            String text = reader.extract(file);
            TargetCareer career = careerId == null || careerId.isBlank() ? null : activeCareer(careerId.strip());
            List<RetrievedPassage> passages = grounding(text, career);
            // What leaves the server has its contact lines masked (v2 plan 6.3). The embedding above stays local and reads the
            // CV as it is; the quotes the model returns are checked against the text it was shown.
            String sent = OutboundRedactor.redactCv(text);

            long started = System.nanoTime();
            CvReviewModel.Reply reply;
            try {
                reply = guard.generate(userId, () -> LlmCall.as(LlmUse.COACHING, userId,
                        () -> model.review(prompt.messages(passages, sent, career), prompt.schema(career))));
            } catch (ModelUnavailableException e) {
                throw new Unavailable("the model did not review: " + e.getMessage());
            }
            Stored feedback;
            try {
                feedback = checks.apply(reply, sent, career);
            } catch (CvReviewChecks.Rejected e) {
                log.info("CV review rejected after {} ms: {}; {} prompt tokens, {} generated",
                        (System.nanoTime() - started) / 1_000_000, e.getMessage(), reply.promptTokens(),
                        reply.generatedTokens());
                throw new Unavailable("the reply was rejected: " + e.getMessage());
            }
            log.info("CV review generated in {} ms: {} prompt tokens, {} generated, {} of {} suggestions kept, "
                    + "{} dropped for their label, {} skills downgraded, {} passages",
                    (System.nanoTime() - started) / 1_000_000, reply.promptTokens(), reply.generatedTokens(),
                    feedback.checks().kept(), feedback.checks().produced(), feedback.checks().labelsDropped(),
                    feedback.checks().skillsDowngraded(), passages.size());
            return store(userId, career, text, feedback, passages);
        });
    }

    public List<CvReviewView.Summary> list(long userId) {
        List<CvReview> found = reviews.findByUserIdOrderByCreatedAtDescIdDesc(userId);
        Map<String, String> titles = careerTitles();
        return found.stream().map(r -> new CvReviewView.Summary(r.getId(), r.getCreatedAt(), careerOf(r, titles)))
                .toList();
    }

    public CvReviewView open(long userId, long cvReviewId) {
        CvReview review = reviews.findByIdAndUserId(cvReviewId, userId).orElseThrow(NotFound::new);
        return view(review, careerTitles());
    }

    private List<RetrievedPassage> grounding(String text, TargetCareer career) {
        try {
            float[] vector = embeddings.embed(List.of(text)).get(0);
            String profile = career == null ? null : "profile-" + career.careerId().toLowerCase(Locale.ROOT);
            List<RetrievedPassage> passages = retrieval.passagesOfDocuments(guidanceDocuments, profile, vector);
            // Refuse rather than guess (G-e point 2): without the CV guidance, or the career's profile, no model call.
            if (passages.stream().noneMatch(p -> !p.documentId().equals(profile))) {
                throw new Unavailable("the knowledge base holds no CV-preparation passage");
            }
            if (profile != null && passages.stream().noneMatch(p -> p.documentId().equals(profile))) {
                throw new Unavailable("the knowledge base holds no profile passage for the chosen career");
            }
            return passages;
        } catch (ModelUnavailableException | KnowledgeBaseUnavailableException e) {
            throw new Unavailable("the CV could not be embedded: " + e.getMessage());
        }
    }

    private CvReviewView store(long userId, TargetCareer career, String text, Stored feedback,
            List<RetrievedPassage> passages) {
        Grounding grounding = new Grounding(retrieval.kbVersion(), passages.stream()
                .map(p -> new Grounding.Passage(p.passageKey(), p.documentId(), p.rank(), p.similarity())).toList());
        try {
            CvReview saved = tx.execute(status -> reviews.saveAndFlush(new CvReview(userId,
                    career == null ? null : career.careerId(), text, feedback, grounding, Instant.now(clock))));
            if (career != null) {
                // remembered for later conversations, when the student's memory is on (item M3)
                memory.noteCareer(userId, MemoryStore.Topic.CV_REVIEWED, career.careerId(), "cv-review:" + saved.getId());
            }
            return view(saved, careerTitles());
        } catch (DataIntegrityViolationException e) {
            // The student was deleted while the review ran (FR-10; administrator specification A9): the key refuses it.
            log.info("A CV review finished after its student was deleted; nothing was stored");
            throw new Unavailable("the student no longer exists");
        }
    }

    private TargetCareer activeCareer(String careerId) {
        List<TargetCareer> found = jdbc.query("SELECT career_id, title, required_skills FROM career_records "
                + "WHERE career_id = ? AND status = 'active'", (rs, row) -> new TargetCareer(rs.getString("career_id"),
                        rs.getString("title"), skills(rs.getString("required_skills"))), careerId);
        if (found.isEmpty()) {
            throw new CareerNotSelectable();
        }
        return found.get(0);
    }

    private List<String> skills(String requiredSkills) {
        return Arrays.stream(requiredSkills.split(Pattern.quote(careerRules.skillSeparator()), -1)).map(String::strip)
                .filter(s -> !s.isEmpty()).toList();
    }

    /** Every career's title, retired ones too: a past review keeps its career (G-b exceptions). */
    private Map<String, String> careerTitles() {
        return jdbc.query("SELECT career_id, title FROM career_records", rs -> {
            Map<String, String> titles = new java.util.HashMap<>();
            while (rs.next()) {
                titles.put(rs.getString(1), rs.getString(2));
            }
            return titles;
        });
    }

    private static CvReviewView.Career careerOf(CvReview review, Map<String, String> titles) {
        return review.getCareerId() == null ? null
                : new CvReviewView.Career(review.getCareerId(), titles.getOrDefault(review.getCareerId(),
                        review.getCareerId()));
    }

    private CvReviewView view(CvReview review, Map<String, String> titles) {
        Stored f = review.getStructuredFeedback();
        List<RetrievedFrom> sources = review.getGrounding().passages().stream().map(Grounding.Passage::documentId)
                .distinct().map(id -> new RetrievedFrom(id, register.title(id))).toList();
        return new CvReviewView(review.getId(), review.getCreatedAt(), careerOf(review, titles), f.content(),
                f.structure(), f.presentation(), f.relevance(), sources, CvAnalysis.analyse(review.getSubmittedCv()));
    }
}
