package com.careerguidance.backend.assistant;

import java.util.List;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalRules;

/**
 * Replies that are fixed text and make no model call: the answer to a question the platform has no data for (item T5).
 * Fixed because the rule they enforce is not one to leave to a model's wording: no pay, demand, vacancy or hiring-chance
 * claim until a sourced labour-market source is in the knowledge base (design record 6.1). The model's own rule 3 stays
 * as the backstop for a message the keyword rules did not catch.
 */
@Component
public class FixedReplies {

    private final NotCoveredReply notCovered;
    private final RetrievalRules rules;

    public FixedReplies(NotCoveredReply notCovered, RetrievalRules rules) {
        this.notCovered = notCovered;
        this.rules = rules;
    }

    /** Pay, demand and the chance of being hired: the platform holds no sourced data, and says what it does hold. */
    Reply payAndDemand() {
        return new Reply("The platform has no sourced data on pay, on how much demand there is for a job, or on the "
                + "chances of being hired, so it won't guess at any of them. It can help with: "
                + notCovered.coveredTopics() + ".", new Grounding(rules.kbVersion(), List.of()));
    }
}
