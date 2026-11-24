package com.careerguidance.backend.assistant;

import java.util.List;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalRules;

/**
 * Replies that are fixed text and make no model call: the answer to a question the platform has no data for
 * (item T5) and the reply to a student in distress (item T4).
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

    /**
     * A student who sounds distressed (item T4). The model never improvises this: it is fixed, kind, and points to people.
     * It names no telephone number or address, because a number is named only once it is read on the organisation's own page or a
     * Kenyan government page (Decision 60; design record O1; Decision 158, A2). It offers to carry on, and does not insist.
     *
     * <p>Helplines read for Decision 158 on 2026-11-24, and none confirmed, so none is named:
     * <ul>
     * <li>Kenya Red Cross Society, https://www.redcross.or.ke/?p=56: the page lists "Toll Free: 1199" under "Call Us Anytime" and says
     * nothing of what the line is for, so it is not named as a counselling line (its 2023 publication that is said to describe it
     * returns 404 at the address found);</li>
     * <li>Befrienders Kenya: https://befrienders.org/find-support-now/befrienders-kenya/ and /befrienders-kenya/ return 404 and
     * https://www.befrienderskenya.org/ is a placeholder page with no number;</li>
     * <li>999 and 112: the National Police Service's customer service charter
     * (https://nationalpolice.go.ke/sites/default/files/2025-01/NPS%20Customer%20Service%20Charter.pdf) could not be read as text, its
     * home page answered with a certificate error, and https://www.interior.go.ke/ shows no number; the reply keeps saying "your
     * local emergency services", with no number.</li>
     * </ul>
     * Add a number here only after its page is read and its URL and date are written in this list.
     */
    Reply distress() {
        return new Reply(DISTRESS, new Grounding(rules.kbVersion(), List.of()));
    }

    /** The words of {@link #distress()}, which the interest check's own-words answers also get (Decision 95(a)). */
    public static final String DISTRESS = "I'm really sorry you're feeling this way, and I'm glad you said so. You don't have to deal "
            + "with it alone: please talk to someone you trust, or to your university's counselling service, "
            + "today if you can. If you are in immediate danger, contact your local emergency services. When you "
            + "feel ready, I'm happy to carry on with your career questions. If you meant the pressure of applications, exams or "
            + "the job search, ask me about the task itself, for example which applications to send first or how to plan this "
            + "week, and I will help.";

    /**
     * "Tell me more" when the passages of the answer to extend can no longer be loaded (the knowledge base changed between
     * the two): no model call, because the model would be answering from nothing.
     */
    Reply cannotAddMore() {
        return new Reply("I can't add to that answer now. Please ask your question again and I will look it up afresh.",
                new Grounding(rules.kbVersion(), List.of()));
    }

    /** Pay, demand and the chance of being hired: the platform holds no sourced data, and says what it does hold. */
    Reply payAndDemand() {
        return new Reply("The platform has no sourced data on pay, on how much demand there is for a job, or on the "
                + "chances of being hired, so it won't guess at any of them. It can help with: "
                + notCovered.coveredTopics() + ".", new Grounding(rules.kbVersion(), List.of()));
    }
}
