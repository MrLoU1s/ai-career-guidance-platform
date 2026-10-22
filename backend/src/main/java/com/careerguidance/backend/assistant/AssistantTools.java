package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.ProfileLimits;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;
import com.careerguidance.backend.recommendation.CareerRanking.UnavailableNowException;
import com.careerguidance.backend.recommendation.ProfileInsufficientException;
import com.careerguidance.backend.recommendation.RecommendationService;
import com.careerguidance.backend.recommendation.RecommendationView;

/**
 * The tools of the assistant (design record 3.5; items A1a to A1e), chosen by rules from the intent and what the message
 * names, never by the model: this server cannot afford a second call to choose. A tool's result is a card (item A3) and, for
 * the tools that answer whole, a short fixed sentence; the one model call is made only when the tool leaves the question to
 * the guidance flow.
 *
 * <p>The rules that bind every tool (design record 3.5): the student is {@code turn.userId()}, from the token, never anything
 * the message or the model says; each tool reads only that student's data; and no tool writes personal data. A change to the
 * profile is only <em>proposed</em> here, as a card; the student's click makes the screen call {@code PUT /api/profile}, so
 * FR-02's caps and errors apply and the assistant never saves anything itself.
 */
@Component
public class AssistantTools {

    static final String RECOMMENDED = "Here are the careers that fit the profile you have written, in order. Open any of them to "
            + "read what the work involves and how to enter it.";
    static final String PROFILE_NEEDED = "I can't suggest careers yet: " + lowerFirst(ProfileInsufficientException.MESSAGE);
    static final String UNAVAILABLE = "I can't produce your recommendations right now. Please try again in a little while.";
    static final String WHICH_TWO = "Which two careers would you like to compare? Name both in your message, for example "
            + "\"Compare the first career with the second\", or ask for your recommendations first.";
    static final String SKILLS_FULL = "Your skills list is full, so I can't offer to add to it. You can remove one on your profile first.";

    private static final String LAST_CV_REVIEW = """
            SELECT r.cv_review_id, c.title,
                   (SELECT string_agg(e->>'skill', '; ') FROM jsonb_array_elements(
                        CASE WHEN jsonb_typeof(r.structured_feedback->'relevance') = 'array'
                             THEN r.structured_feedback->'relevance' ELSE '[]'::jsonb END) e
                    WHERE (e->>'shown')::boolean = true) AS shown,
                   (SELECT string_agg(e->>'skill', '; ') FROM jsonb_array_elements(
                        CASE WHEN jsonb_typeof(r.structured_feedback->'relevance') = 'array'
                             THEN r.structured_feedback->'relevance' ELSE '[]'::jsonb END) e
                    WHERE (e->>'shown')::boolean = false) AS not_shown
            FROM cv_reviews r LEFT JOIN career_records c ON c.career_id = r.career_id
            WHERE r.user_id = ?
            ORDER BY r.created_at DESC, r.cv_review_id DESC
            LIMIT 1""";

    private final RecommendationService recommendations;
    private final CareerFacts facts;
    private final ProfileService profiles;
    private final JdbcTemplate jdbc;
    private final RetrievalRules retrievalRules;
    private final NextStepSuggestion suggestion;

    public AssistantTools(RecommendationService recommendations, CareerFacts facts, ProfileService profiles,
            JdbcTemplate jdbc, RetrievalRules retrievalRules) {
        this.recommendations = recommendations;
        this.facts = facts;
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.retrievalRules = retrievalRules;
        this.suggestion = new NextStepSuggestion(profiles, jdbc);
    }

    /**
     * Runs the tool the turn calls for, or the guidance flow. A tool that answers whole makes no model call; a tool that
     * only adds a card (career facts, the last CV review) lets the guidance flow answer and attaches the card to its reply.
     *
     * @param guidance runs the guidance flow when the tools leave the question to it
     */
    Reply handle(TurnContext turn, Supplier<Reply> guidance) {
        switch (turn.detection().intent()) {
            case RECOMMEND -> {
                return recommend(turn);
            }
            case COMPARE -> {
                return compare(turn);
            }
            case PROFILE_UPDATE -> {
                Optional<Reply> proposal = proposeSkills(turn);
                if (proposal.isPresent()) {
                    return proposal.get();
                }
            }
            case CAREER_FACTS -> {
                return withCards(guidance.get(), careerFactsCard(turn).stream().toList());
            }
            case CV_HELP -> {
                return withCards(guidance.get(), lastCvReviewCard(turn.userId()).stream().toList());
            }
            case NEXT_STEP -> {
                return whatNext(turn);
            }
            default -> {
            }
        }
        return guidance.get();
    }

    // ---- "okay, now what?" (where-to-start plan, Phase 1) ------------------------------------------------------------------

    /**
     * What the student could do next, by rule from their progress (item J2), the flow the conversation has just finished and the
     * career it is about; no retrieval and no model call. Reads only the caller's own data, like every tool.
     */
    Reply whatNext(TurnContext turn) {
        String focus = turn.state().focusCareerId();
        WhatNext.Composed composed = WhatNext.compose(suggestion.forUser(turn.userId()), turn.state().endedFlow(), focus,
                focus == null ? null : turn.careerTitles().get(focus));
        return fixed(composed.text(), "next_step", List.of())
                .withMeta(Map.of("actions", composed.buttons().stream().map(NextStep::toMap).toList()));
    }

    // ---- A1a: my recommendations -----------------------------------------------------------------------------------------

    private Reply recommend(TurnContext turn) {
        try {
            RecommendationView view = recommendations.recommend(turn.userId());
            List<Map<String, Object>> items = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            for (RecommendationView.Result result : view.results()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("rank", result.rank());
                item.put("careerId", result.careerId());
                item.put("title", result.title());
                item.put("industry", result.industry());
                item.put("description", result.description());
                item.put("requiredSkills", result.requiredSkills());
                item.put("entryRoutes", result.entryRoutes());
                item.put("routeNotes", result.routeNotes());
                items.add(item);
                ids.add(result.careerId());
            }
            Reply reply = fixed(RECOMMENDED, "recommendations", List.of(new Card(Card.RECOMMENDATIONS, Map.of("items", items))));
            return reply.withState(turn.state().withListed(ids));
        } catch (ProfileInsufficientException e) {
            return fixed(PROFILE_NEEDED, "recommendations", List.of())
                    .withMeta(Map.of("actions", List.of(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap())));
        } catch (UnavailableNowException e) {
            return fixed(UNAVAILABLE, "recommendations", List.of());
        }
    }

    // ---- A1b: career facts, A1d: my last CV review ---------------------------------------------------------------------------

    private Optional<Card> careerFactsCard(TurnContext turn) {
        String careerId = careerIds(turn).stream().findFirst().orElse(null);
        return careerId == null ? Optional.empty()
                : facts.of(careerId).map(data -> new Card(Card.CAREER_FACTS, data));
    }

    private Optional<Card> lastCvReviewCard(long userId) {
        List<Map<String, Object>> found = jdbc.queryForList(LAST_CV_REVIEW, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> row = found.get(0);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("cvReviewId", row.get("cv_review_id"));
        data.put("careerTitle", row.get("title"));
        data.put("shownSkills", list((String) row.get("shown")));
        data.put("notShownSkills", list((String) row.get("not_shown")));
        return Optional.of(new Card(Card.LAST_CV_REVIEW, data));
    }

    // ---- A1c: compare two careers --------------------------------------------------------------------------------------------

    private Reply compare(TurnContext turn) {
        List<String> ids = careerIds(turn);
        List<Map<String, Object>> both = new ArrayList<>();
        for (String id : ids) {
            facts.of(id).ifPresent(both::add);
            if (both.size() == 2) {
                break;
            }
        }
        if (both.size() < 2) {
            return fixed(WHICH_TWO, "compare", List.of());
        }
        String text = "Here are " + both.get(0).get("title") + " and " + both.get(1).get("title")
                + " side by side, as the platform's career records state them.";
        return fixed(text, "compare", List.of(new Card(Card.COMPARISON, Map.of("careers", both))));
    }

    // ---- A1e: propose a profile change -------------------------------------------------------------------------------------------

    /**
     * "Add Python to my skills": offers the change as a card with Add and No. The profile is read, never written; the card
     * carries only the skills the student does not already have. Empty when the message names no skill of the vocabulary, so
     * the guidance flow answers it as a question.
     */
    private Optional<Reply> proposeSkills(TurnContext turn) {
        List<String> named = turn.entities().skills();
        if (named.isEmpty()) {
            return Optional.empty();
        }
        ProfileView profile = profiles.view(turn.userId());
        Set<String> have = new LinkedHashSet<>();
        profile.declaredSkills().forEach(skill -> have.add(skill.toLowerCase(Locale.ROOT)));
        List<String> toAdd = named.stream().filter(skill -> !have.contains(skill.toLowerCase(Locale.ROOT))).distinct().toList();
        if (toAdd.isEmpty()) {
            return Optional.of(fixed(String.join(", ", named) + (named.size() == 1 ? " is" : " are")
                    + " already on your profile.", "profile-change", List.of()));
        }
        int room = ProfileLimits.MAX_SKILLS - profile.declaredSkills().size();
        if (room <= 0) {
            return Optional.of(fixed(SKILLS_FULL, "profile-change", List.of())
                    .withMeta(Map.of("actions", List.of(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap()))));
        }
        List<String> offered = toAdd.subList(0, Math.min(room, toAdd.size()));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", "ADD_SKILLS");
        data.put("skills", offered);
        data.put("prompt", "Add " + String.join(", ", offered) + " to the skills on your profile?");
        return Optional.of(fixed("I can add that to your profile. Nothing changes unless you press Add.", "profile-change",
                List.of(new Card(Card.CONFIRM, data))).withMeta(Map.of("actions", List.of())));
    }

    // ---- shared ----------------------------------------------------------------------------------------------------------------

    /** The careers a message is about, in order: those it names or points to, then the one in focus. */
    static List<String> careerIds(TurnContext turn) {
        Set<String> ids = new LinkedHashSet<>(turn.entities().careerIds());
        if (turn.state().focusCareerId() != null) {
            ids.add(turn.state().focusCareerId());
        }
        return List.copyOf(ids);
    }

    /** A reply the platform wrote and no model did: an empty grounding record, the tool noted, its cards attached. */
    private Reply fixed(String text, String tool, List<Card> cards) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("tool", tool);
        return withCards(new Reply(text, new Grounding(retrievalRules.kbVersion(), List.of()), meta, null), cards);
    }

    private static Reply withCards(Reply reply, List<Card> cards) {
        if (cards.isEmpty()) {
            return reply;
        }
        return reply.withMeta(Map.of("cards", cards.stream().map(Card::toMap).toList()));
    }

    private static List<String> list(String joined) {
        return joined == null || joined.isBlank() ? List.of() : List.of(joined.split("; "));
    }

    private static String lowerFirst(String text) {
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
