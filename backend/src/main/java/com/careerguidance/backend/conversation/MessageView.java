package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.careerguidance.backend.assistant.NextStep;
import com.careerguidance.backend.knowledge.DocumentRegister;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One message as the student sees it. An answer carries its "Retrieved from:" documents, by title, in rank order, then
 * those of the carried passages it cites (G-e point 8; Decision 66(e)); a not-covered reply and the student's own messages
 * carry none. An answer may also carry next-step buttons (item A2): where each goes and what it says, chosen by the
 * platform and stored with the message, and cards (item A3): data the platform built from its own records, which the screen draws.
 * Ranks, similarities and passage identifiers stay in the stored grounding record:
 * they are for the audit, not the student.
 *
 * <p>A step of a flow can end with a line that belongs below its buttons ({@code afterActions}: Decision 83(g)(1) and (4) give "Or tell
 * me in your own words." and the counselling pointer there); the platform wrote it, and it is null for every other message.
 *
 * <p>The text keeps the model's own passage numbers. {@code citations} tells the screen where each one points: the number
 * a marker shows is the position of its passage's document in {@code retrievedFrom}, counted from 1 (item T1;
 * Decision 66(f)). A number not listed is not a marker the platform checked, and is shown as the text has it.
 *
 * <p>An answer of version 2's guidance turn (Decision 92(d)) lists only the documents it cites, since its tools may have read many,
 * and {@code webSources} the web pages it cites, each under its {@code [Wn]} number with the site, the title, the address the
 * search returned and the date it was read (v2 plan 6.6). {@code rateable} says whether "Helpful / not helpful" may be pressed.
 *
 * <p>Since Sprint 8B (E3; Decision 100(i)) each message also says where it sits in the conversation's tree: the message it follows,
 * which version it is of how many, the ids of the versions either side (null at either end), whether it is an answer the student
 * stopped, and whether it can be written again (an answer to a message the student sent).
 */
public record MessageView(Long messageId, String sender, String content, Instant createdAt,
        List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations,
        List<java.util.Map<String, Object>> cards, @JsonInclude(JsonInclude.Include.NON_NULL) String afterActions,
        Boolean helpful, List<WebSource> webSources, boolean rateable, Long parentId, int version, int versions,
        Long previousVersionId, Long nextVersionId, boolean stopped, boolean regenerable) {

    /**
     * A message with no place among versions given (E3): the form every message had before Sprint 8B, as the only version of itself.
     */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations,
            List<java.util.Map<String, Object>> cards, String afterActions, Boolean helpful, List<WebSource> webSources,
            boolean rateable) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, citations, cards, afterActions, helpful, webSources,
                rateable, null, 1, 1, null, null, false, false);
    }

    /**
     * The same message with its place in the conversation's tree (E3 plan §5.17): its parent, its position among its versions and
     * their number, the versions either side, and whether it is an answer to the student's message, which can be written again.
     */
    MessageView inTree(Long parent, ConversationTree.Versions place, boolean stoppedAnswer, boolean canRegenerate) {
        return new MessageView(messageId, sender, content, createdAt, retrievedFrom, actions, citations, cards, afterActions, helpful,
                webSources, rateable, parent, place.index(), place.count(), place.previous(), place.next(), stoppedAnswer,
                canRegenerate);
    }

    /** A message of the form before web sources existed. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations,
            List<java.util.Map<String, Object>> cards, String afterActions, Boolean helpful) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, citations, cards, afterActions, helpful, List.of(),
                !retrievedFrom.isEmpty());
    }

    /**
     * A web page an answer cites.
     *
     * @param number the number its marker uses: {@code [W2]} is 2
     * @param readOn the day the search read it, as the answer says it
     */
    public record WebSource(int number, String site, String title, String url, String readOn) {
    }

    /** A message with no vote on it (item X3): the form every message was built in before the vote existed. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations,
            List<java.util.Map<String, Object>> cards, String afterActions) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, citations, cards, afterActions, null);
    }

    /** A message with no line below its buttons. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations,
            List<java.util.Map<String, Object>> cards) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, citations, cards, null);
    }

    /** A message with no buttons, markers or cards. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom) {
        this(messageId, sender, content, createdAt, retrievedFrom, List.of(), List.of(), List.of());
    }

    /** A message with buttons and no markers or cards. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, List.of(), List.of());
    }

    /** A message with buttons and markers and no cards. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, citations, List.of());
    }

    public record RetrievedFrom(String documentId, String title) {
    }

    /**
     * @param number the passage number as the model wrote it in the text
     * @param source the position, from 1, of its passage's document in {@code retrievedFrom}
     */
    public record Citation(int number, int source) {
    }

    static MessageView of(Message message, DocumentRegister register) {
        boolean secondVersion = message.getMeta() != null && message.getMeta().get("turn") instanceof Number turn
                && turn.intValue() >= 2;
        List<String> documents = message.getGrounding() == null ? List.of()
                : secondVersion ? citedDocuments(message) : message.getGrounding().documents();
        List<RetrievedFrom> sources = documents.stream().map(id -> new RetrievedFrom(id, register.title(id))).toList();
        List<NextStep> actions = message.getMeta() != null && message.getMeta().get("actions") instanceof List<?> stored
                ? stored.stream().map(NextStep::from).filter(java.util.Objects::nonNull).toList() : List.of();
        Grounding grounding = message.getGrounding();
        boolean rateable = message.getSender() == Message.Sender.ASSISTANT && grounding != null
                && (!grounding.passages().isEmpty() || !grounding.tools().isEmpty() || !grounding.web().isEmpty());
        return new MessageView(message.getId(), message.getSender().name(), message.getContent(),
                message.getCreatedAt(), sources, actions, citationsOf(message, documents), cardsOf(message), afterActionsOf(message),
                message.getHelpful(), webSourcesOf(message), secondVersion ? rateable : !sources.isEmpty());
    }

    /** The documents of the passages the answer cites, each once, in the order first cited. */
    private static List<String> citedDocuments(Message message) {
        List<String> documents = new ArrayList<>();
        if (!(message.getMeta().get("citations") instanceof List<?> stored)) {
            return documents;
        }
        for (Object entry : stored) {
            if (entry instanceof java.util.Map<?, ?> citation && citation.get("passage") instanceof String passage) {
                message.getGrounding().passages().stream().filter(p -> p.passageId().equals(passage)).findFirst()
                        .map(Grounding.Passage::documentId).filter(id -> !documents.contains(id)).ifPresent(documents::add);
            }
        }
        return documents;
    }

    /** The web pages the answer cites, in the order of their numbers. */
    private static List<WebSource> webSourcesOf(Message message) {
        if (message.getGrounding() == null || message.getMeta() == null
                || !(message.getMeta().get("web_citations") instanceof List<?> cited)) {
            return List.of();
        }
        List<Integer> numbers = new ArrayList<>();
        cited.forEach(n -> {
            if (n instanceof Number number) {
                numbers.add(number.intValue());
            }
        });
        return message.getGrounding().web().stream().filter(source -> numbers.contains(source.number()))
                .sorted(java.util.Comparator.comparingInt(Grounding.WebSource::number))
                .map(source -> new WebSource(source.number(), source.site(), source.title(), source.url(), source.readOn()))
                .toList();
    }

    /** The line the platform put below the answer's buttons, or null. */
    private static String afterActionsOf(Message message) {
        return message.getMeta() != null && message.getMeta().get(AFTER_ACTIONS) instanceof String line && !line.isBlank() ? line : null;
    }

    /** The key in {@code messages.meta} of the line shown below a step's buttons. */
    public static final String AFTER_ACTIONS = "after_actions";

    /** The cards the platform stored with the answer; an entry without a type is not shown. */
    private static List<java.util.Map<String, Object>> cardsOf(Message message) {
        if (message.getMeta() == null || !(message.getMeta().get("cards") instanceof List<?> stored)) {
            return List.of();
        }
        List<java.util.Map<String, Object>> cards = new ArrayList<>();
        for (Object entry : stored) {
            if (entry instanceof java.util.Map<?, ?> card && card.get("type") instanceof String) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> typed = (java.util.Map<String, Object>) card;
                cards.add(typed);
            }
        }
        return List.copyOf(cards);
    }

    /** The markers the platform checked when it stored the answer, each pointing at an entry of the sources line. */
    private static List<Citation> citationsOf(Message message, List<String> documents) {
        if (message.getGrounding() == null || message.getMeta() == null
                || !(message.getMeta().get("citations") instanceof List<?> stored)) {
            return List.of();
        }
        List<Citation> citations = new ArrayList<>();
        for (Object entry : stored) {
            if (entry instanceof java.util.Map<?, ?> citation && citation.get("n") instanceof Number number
                    && citation.get("passage") instanceof String passage) {
                message.getGrounding().passages().stream().filter(p -> p.passageId().equals(passage)).findFirst()
                        .map(p -> documents.indexOf(p.documentId()) + 1).filter(position -> position > 0)
                        .ifPresent(position -> citations.add(new Citation(number.intValue(), position)));
            }
        }
        return List.copyOf(citations);
    }
}
