package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

/**
 * The reply to a question the knowledge base does not cover (design record, item T2). It makes no model call, as FR-03
 * requires, and it starts with the fixed reply that always said what the knowledge base covers. It adds, from data:
 * <ul>
 * <li>the topic the question came nearest to, when it came close ("nearest" among the passages just below the
 *     threshold, so it is a hint and never an answer);</li>
 * <li>a pointer to the page that does the job, when the message was about a module the platform has (recommending
 *     careers, reviewing a CV, setting up a profile). Voted intents are only ever offered, never acted on (see
 *     {@link IntentRouter}).</li>
 * </ul>
 * The nearest topic's category is also noted with the message, for the gap log (item X3), which holds no student text.
 */
@Component
public class NotCoveredReplies {

    private static final Map<Intent, String> OFFERS = new LinkedHashMap<>();

    static {
        OFFERS.put(Intent.RECOMMEND, "That sounds like a question for the Recommendations page, which suggests careers "
                + "from your profile.");
        OFFERS.put(Intent.CV_HELP, "That sounds like a job for the CV Review page, which reviews a CV you upload.");
        OFFERS.put(Intent.PROFILE_BUILD, "You can set that up on the Profile page.");
        OFFERS.put(Intent.PROFILE_UPDATE, "You can change that on the Profile page.");
    }

    private final NotCoveredReply base;
    private final DocumentRegister register;
    private final double threshold;
    private final double nearMissMargin;

    @Autowired
    public NotCoveredReplies(NotCoveredReply base, DocumentRegister register,
            com.careerguidance.backend.knowledge.RetrievalService retrieval, AssistantProperties settings) {
        this(base, register, retrieval.similarityThreshold(), settings.notCovered().nearMissMargin());
    }

    NotCoveredReplies(NotCoveredReply base, DocumentRegister register, double threshold, double nearMissMargin) {
        this.base = base;
        this.register = register;
        this.threshold = threshold;
        this.nearMissMargin = nearMissMargin;
    }

    Reply compose(Retrieval found, Detection detection) {
        Set<String> near = new LinkedHashSet<>();
        String nearest = null;
        for (RetrievedPassage passage : found.considered()) {
            String category = register.category(passage.documentId());
            if (category == null) {
                continue;
            }
            if (nearest == null) {
                nearest = category;
            }
            if (passage.similarity() >= threshold - nearMissMargin && near.size() < 2) {
                near.add(category);
            }
        }
        StringBuilder text = new StringBuilder(base.text());
        List<String> labels = new ArrayList<>();
        near.forEach(category -> labels.add(NotCoveredReply.nearLabel(category)));
        if (!labels.isEmpty()) {
            text.append(" The closest to what you asked is ").append(String.join(" and ", labels)).append('.');
        }
        String offer = OFFERS.get(detection.intent());
        if (offer != null) {
            text.append(' ').append(offer);
        }
        Map<String, Object> notes = new LinkedHashMap<>();
        notes.put("covered", false);
        if (nearest != null) {
            notes.put("nearest_category", nearest);
        }
        return new Reply(text.toString(), new Grounding(found.kbVersion(), List.of()), notes, null);
    }
}
