package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.AssistantEngine;
import com.careerguidance.backend.assistant.AssistantProperties;
import com.careerguidance.backend.assistant.ConversationDigest;
import com.careerguidance.backend.assistant.ConversationState;
import com.careerguidance.backend.assistant.Reply;
import com.careerguidance.backend.assistant.TurnListener;
import com.careerguidance.backend.interview.InterviewExceptions;
import com.careerguidance.backend.knowledge.DocumentRegister;

/**
 * FR-03 / UC-03: a student's conversations and the messages recorded in them (Figure 4.4). The turn itself, from
 * question to answer, is the assistant's (Decision 64); this service owns the storage around it.
 *
 * <p>Since Sprint 8B (E3; Decision 100(i); {@code e3-conversation-branches-plan.md}) a conversation's messages are a tree: each
 * follows its parent, versions share a parent, and the conversation's head ends the path the student is looking at. Every read here
 * is of that path. An edit, a regeneration and a switch move the head; what the memory job wrote from the conversation is then taken
 * back ({@link ConversationDigest#pathChanged}), so nothing said on a branch no longer shown reaches a prompt, a summary, a
 * suggestion, a recap or a greeting. A conversation can also be deleted and renamed (Decision 112(f)).
 *
 * <p>Nothing about the question or the answer is logged: they are stored, by design, only in the messages
 * table with their grounding record.
 */
@Service
public class ConversationService {

    /** Titles of conversations a button started, by flow (Decision 112(f); Decision 113(d)). */
    static final Map<String, String> FLOW_TITLES = Map.of(
            "onboarding", "Setting up my profile",
            "exploration", "Exploring what might suit me",
            "cv-coaching", "Talking through my CV coaching",
            "record", "Filling in my record");

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final DocumentRegister register;
    private final AssistantEngine assistant;
    private final GenerationGuard guard;
    private final TransactionTemplate tx;
    private final ConversationDigest digest;
    private final GapLog gaps;
    private final TurnStops stops;
    private final int maxVersions;
    private final ConversationTitles titles;

    public ConversationService(ConversationRepository conversations, MessageRepository messages,
            DocumentRegister register, AssistantEngine assistant, GenerationGuard guard, TransactionTemplate tx,
            ConversationDigest digest, GapLog gaps, TurnStops stops, AssistantProperties settings, ConversationTitles titles) {
        this.titles = titles;
        this.conversations = conversations;
        this.messages = messages;
        this.register = register;
        this.assistant = assistant;
        this.guard = guard;
        this.tx = tx;
        this.digest = digest;
        this.gaps = gaps;
        this.stops = stops;
        this.maxVersions = settings.versions() == null ? 10 : settings.versions().max();
    }

    /** A new conversation; the student's earlier ones are now finished, so they are read for memory (v2 plan 6.9). */
    public ConversationView start(long userId) {
        Conversation saved = conversations.save(new Conversation(userId, Instant.now()));
        digest.afterNewConversation(userId, saved.getId());
        return ConversationView.of(saved, null);
    }

    /**
     * A conversation that begins in a flow (items G1, G2, G4): it is created in the flow's state, titled by what its button started
     * (Decision 112(f)), and holds the assistant's opening message, which the screen shows at once. With no flow it is plain guidance,
     * as before.
     *
     * @throws ConversationNotFoundException for a review that is not the caller's own
     */
    public ConversationView start(long userId, StartRequest request) {
        if (request == null || request.flow() == null) {
            return start(userId);
        }
        Reply opening = assistant.opening(request.flow(), userId, request.coachingRunId());
        ConversationView started = tx.execute(status -> {
            Conversation conversation = new Conversation(userId, Instant.now());
            conversation.changeState(opening.state().toMap());
            conversation.rename(FLOW_TITLES.get(request.flow()));
            Conversation saved = conversations.save(conversation);
            Message first = messages.save(Message.fromAssistant(saved.getId(), opening.text(), opening.grounding(),
                    withState(opening.meta(), opening.state()), Instant.now()));
            saved.moveHead(first.getId());
            return ConversationView.of(saved, saved.getTitle());
        });
        digest.afterNewConversation(userId, started.conversationId());
        return started;
    }

    /**
     * The student came back from the interest check, finished or declined (Decision 83(d)): the exploration they opened it from goes on
     * with its first question, stored as the conversation's next message, with no message of the student's and no model call.
     *
     * @param done the check was finished and its result stored; otherwise the student pressed Not now
     * @throws com.careerguidance.backend.assistant.InterestCheckNotWaitingException when the conversation is not at the triage of an
     *         exploration (it is the caller's own, or the call is a 404 first)
     */
    public MessageView afterInterestCheck(long userId, long conversationId, boolean done) {
        Conversation conversation = owned(userId, conversationId);
        Reply reply = assistant.afterInterestCheck(userId, ConversationState.from(conversation.getState()), done);
        return placed(conversation.getId(), tx.execute(status -> {
            Conversation current = conversations.findById(conversation.getId()).orElseThrow(ConversationNotFoundException::new);
            Message stored = messages.save(Message.fromAssistant(current.getId(), reply.text(), reply.grounding(),
                    withState(reply.meta(), reply.state()), Instant.now()).follows(current.getHeadMessageId()));
            current.moveHead(stored.getId());
            current.changeState(reply.state().toMap());
            return stored;
        }));
    }

    public List<ConversationView> list(long userId) {
        // Guidance only: a practice session of version 1 is read on the interview screen (Decision 99)
        // A conversation with no message has no head: the screen creates one when the first question is asked, so a question that was
        // refused or lost on its way (consent, budget, a failed connection) leaves one behind. It is not a conversation the student had,
        // so it is not listed (8C.4, the assistant's redesign; Decision 125); it is still there for the question to be asked again in.
        List<Conversation> found = conversations.findByUserIdAndKindOrderByStartedAtDescIdDesc(userId, Conversation.Kind.GUIDANCE).stream()
                .filter(c -> c.getHeadMessageId() != null)
                .toList();
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, String> titles = computedTitles(found);
        // the student's own title, else the one written after the first answer (Decision 139), else the first words of the question
        return found.stream().map(c -> ConversationView.of(c, c.getTitle() != null ? c.getTitle()
                : c.getAutoTitle() != null ? c.getAutoTitle() : titles.get(c.getId()))).toList();
    }

    /** Each conversation's title from its first student message on the shown path (E3 plan §5.15). */
    private Map<Long, String> computedTitles(List<Conversation> found) {
        List<Conversation> untitled = found.stream().filter(c -> c.getTitle() == null && c.getHeadMessageId() != null).toList();
        if (untitled.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<ConversationTree.Node>> trees = new HashMap<>();
        Map<Long, String> senders = new HashMap<>();
        for (Object[] row : messages.links(untitled.stream().map(Conversation::getId).toList())) {
            long id = ((Number) row[0]).longValue();
            Long parent = row[1] == null ? null : ((Number) row[1]).longValue();
            long conversation = ((Number) row[2]).longValue();
            trees.computeIfAbsent(conversation, k -> new ArrayList<>()).add(new ConversationTree.Node(id, parent));
            senders.put(id, String.valueOf(row[3]));
        }
        Map<Long, Long> firstAsked = new LinkedHashMap<>();
        for (Conversation conversation : untitled) {
            ConversationTree tree = ConversationTree.of(trees.getOrDefault(conversation.getId(), List.of()));
            tree.path(conversation.getHeadMessageId()).stream().filter(id -> Message.Sender.STUDENT.name().equals(senders.get(id)))
                    .findFirst().ifPresent(id -> firstAsked.put(id, conversation.getId()));
        }
        Map<Long, String> titles = new HashMap<>();
        messages.findAllById(firstAsked.keySet())
                .forEach(m -> titles.put(firstAsked.get(m.getId()), ConversationTitle.of(m.getContent())));
        return titles;
    }

    /** Only the caller's own question is described (Decision 53, D5); nothing about any other student. */
    public AnswerStatusView answerStatus(long userId) {
        return new AnswerStatusView(guard.stateOf(userId).name());
    }

    /** The shown path, root first, each message with its place among its versions (E3 plan §5.14, §5.17). */
    public List<MessageView> messages(long userId, long conversationId) {
        return view(owned(userId, conversationId));
    }

    private List<MessageView> view(Conversation conversation) {
        List<Message> all = messages.findByConversationIdOrderByIdAsc(conversation.getId());
        ConversationTree tree = ConversationTree.ofMessages(all);
        Map<Long, Message> byId = new HashMap<>();
        all.forEach(m -> byId.put(m.getId(), m));
        List<MessageView> shown = new ArrayList<>();
        for (Long id : tree.path(headOf(conversation, all))) {
            Message message = byId.get(id);
            Long parentId = tree.parentOf(id);
            Message parent = parentId == null ? null : byId.get(parentId);
            boolean answer = message.getSender() == Message.Sender.ASSISTANT;
            boolean regenerable = answer && parent != null && parent.getSender() == Message.Sender.STUDENT
                    && message.getParentMessageId() != null && conversation.getKind() == Conversation.Kind.GUIDANCE;
            shown.add(MessageView.of(message, register).inTree(parentId, tree.versions(id), answer && message.isStopped(),
                    regenerable));
        }
        return shown;
    }

    /** The head, or for a conversation from before the head was recorded, its newest message. */
    private static Long headOf(Conversation conversation, List<Message> all) {
        if (conversation.getHeadMessageId() != null) {
            return conversation.getHeadMessageId();
        }
        return all.isEmpty() ? null : all.stream().mapToLong(Message::getId).max().getAsLong();
    }

    /**
     * The assistant answers: its engine runs the turn inside the generation guard (a not-covered question makes no
     * model call, G-e point 2), and the question and the reply are stored together afterwards. On any failure nothing
     * is stored and nothing is retried (G-e point 6).
     */
    public MessageView ask(long userId, long conversationId, String question) {
        return ask(userId, conversationId, question, TurnListener.NONE);
    }

    /** As above, telling {@code listener} each step and the answer as it is written (item B4). */
    public MessageView ask(long userId, long conversationId, String question, TurnListener listener) {
        return ask(userId, conversationId, question, false, listener);
    }

    /**
     * @param more the student pressed "Tell me more" (item X2), which version 2 replaced with follow-up questions (plan M-11): it is
     *        refused, as it always was where it was not offered
     */
    public MessageView ask(long userId, long conversationId, String question, boolean more, TurnListener listener) {
        return ask(userId, conversationId, question, more, false, listener);
    }

    /**
     * @param rewrite "Show me a stronger version" in a practice interview of version 1 (Decision 83(e)); interview practice is now a
     *        session of its own (Decision 99), so a press here is refused as it is in any conversation
     * @throws InterviewExceptions.Earlier for a practice session of version 1: it can be read, and no longer answered
     */
    public MessageView ask(long userId, long conversationId, String question, boolean more, boolean rewrite, TurnListener listener) {
        return ask(userId, conversationId, question, more, rewrite, null, listener);
    }

    /**
     * As above; with {@code editOf}, the student edited that message of theirs (E3 plan §4): the new one takes its parent, is answered
     * as any message, and the head moves to the answer, leaving the old version and everything after it kept and not shown.
     *
     * @throws VersionRefusedException when {@code editOf} is not a message the student sent in this conversation, or already has the
     *         most versions it can have
     */
    public MessageView ask(long userId, long conversationId, String question, boolean more, boolean rewrite, Long editOf,
            TurnListener listener) {
        Conversation conversation = guidance(userId, conversationId);
        if (rewrite) {
            throw new RewriteNotAvailableException();
        }
        if (more) {
            throw new MoreNotAvailableException();
        }
        Instant askedAt = Instant.now();
        String asked = question.strip();
        Long editedParent = null;
        if (editOf != null) {
            Message edited = inConversation(conversationId, editOf);
            if (edited.getSender() != Message.Sender.STUDENT) {
                throw new VersionRefusedException(VersionRefusedException.NOT_EDITABLE);
            }
            refuseOverLimit(conversationId, edited.getId());
            editedParent = edited.getParentMessageId();
        }
        boolean branch = editOf != null;
        Long fixedParent = editedParent;
        AtomicReference<AssistantEngine.TurnBase> base = new AtomicReference<>();
        Reply reply = stops.run(userId, conversationId, () -> assistant.run(userId, conversationId, () -> {
            // read inside the guard: for an append the head as it is now, for an edit the edited message's parent
            Conversation current = conversations.findById(conversationId).orElseThrow(ConversationNotFoundException::new);
            List<Message> all = messages.findByConversationIdOrderByIdAsc(conversationId);
            AssistantEngine.TurnBase start = baseAt(current, branch ? fixedParent : headOf(current, all), all);
            base.set(start);
            return start;
        }, asked, listener));
        MessageView stored = storeTurn(userId, conversation, base.get().parentId(), asked, askedAt, reply, branch);
        // Decision 139: the first answer of a conversation that has no title gets one written, off this thread; it never replaces
        // a title of the student's or of the button that started the conversation, and a distress message is never sent
        if (base.get().parentId() == null && conversation.getTitle() == null && conversation.getAutoTitle() == null) {
            titles.afterFirstAnswer(userId, conversationId, asked, reply.text());
        }
        return stored;
    }

    /**
     * "Regenerate" under an answer (E3 plan §4): the same question answered again by a full turn, from the same place, stored as
     * another version of the answer; the head moves to it.
     *
     * @throws VersionRefusedException when the message is not an answer to the student's message here, or has the most versions
     */
    public MessageView regenerate(long userId, long conversationId, long answerId, TurnListener listener) {
        guidance(userId, conversationId);
        Message answer = inConversation(conversationId, answerId);
        Message question = answer.getSender() != Message.Sender.ASSISTANT || answer.getParentMessageId() == null ? null
                : messages.findById(answer.getParentMessageId()).filter(m -> m.getSender() == Message.Sender.STUDENT).orElse(null);
        if (question == null) {
            throw new VersionRefusedException(VersionRefusedException.NOT_REGENERABLE);
        }
        refuseOverLimit(conversationId, answerId);
        Reply reply = stops.run(userId, conversationId, () -> assistant.run(userId, conversationId, () -> {
            Conversation current = conversations.findById(conversationId).orElseThrow(ConversationNotFoundException::new);
            return baseAt(current, question.getParentMessageId(), messages.findByConversationIdOrderByIdAsc(conversationId));
        }, question.getContent().strip(), listener));
        return placed(conversationId, tx.execute(status -> {
            Message stored = messages.save(Message.fromAssistant(conversationId, reply.text(), reply.grounding(),
                    withState(reply.meta(), reply.state()), reply.trace(), Instant.now()).follows(question.getId()));
            moveHeadTo(userId, conversationId, stored.getId(), reply.state(), true);
            countGaps(reply);
            return stored;
        }));
    }

    /**
     * The version arrows (E3 plan §4): the head moves to the newest last message under {@code messageId}, the branch as the student
     * left it, and the conversation's state follows it. Refused while an answer of the student's is being written (§5.13).
     *
     * @return the shown path after the switch
     */
    public List<MessageView> switchTo(long userId, long conversationId, long messageId) {
        Conversation conversation = guidance(userId, conversationId);
        refuseWhileAnswering(userId);
        inConversation(conversationId, messageId);
        List<Message> all = messages.findByConversationIdOrderByIdAsc(conversationId);
        ConversationTree tree = ConversationTree.ofMessages(all);
        Long leaf = tree.newestLeafUnder(messageId);
        if (!leaf.equals(conversation.getHeadMessageId())) {
            Message last = all.stream().filter(m -> m.getId().equals(leaf)).findFirst().orElseThrow();
            ConversationState state = stateOf(last, conversation, false);
            tx.executeWithoutResult(status -> moveHeadTo(userId, conversationId, leaf, state, true));
        }
        return view(owned(userId, conversationId));
    }

    /** The student pressed Stop (E3 plan §6): their turn in this conversation, if one is running, stops and stores what it wrote. */
    public void stop(long userId, long conversationId) {
        owned(userId, conversationId);
        stops.stop(userId, conversationId);
    }

    /**
     * Deletes one of the student's conversations with everything held for it (Decision 112(f)): its messages and versions, summaries,
     * recap and "Welcome back" by the database's cascade, and the memory suggestions from it that wait to be kept. Kept items stay.
     */
    public void delete(long userId, long conversationId) {
        Conversation conversation = guidance(userId, conversationId);
        refuseWhileAnswering(userId);
        tx.executeWithoutResult(status -> {
            digest.conversationDeleted(userId, conversationId);
            conversations.delete(conversation);
        });
    }

    /** The student's own name for a conversation; blank gives back the title computed from its first question. */
    public ConversationView rename(long userId, long conversationId, String title) {
        guidance(userId, conversationId);
        String name = title == null ? "" : title.strip().replaceAll("\\s+", " ");
        return tx.execute(status -> {
            Conversation conversation = conversations.findById(conversationId).orElseThrow(ConversationNotFoundException::new);
            conversation.rename(name.isEmpty() ? null : name);
            return list(userId).stream().filter(c -> c.conversationId().equals(conversationId)).findFirst()
                    .orElse(ConversationView.of(conversation, conversation.getTitle()));
        });
    }

    // ---- the tree --------------------------------------------------------------------------------------------------------------

    /**
     * Where a turn after {@code parentId} starts: the path up to it, which is its history, and the state stored after it (E3 plan §4).
     * A message stored before Sprint 8B has no stored state: the conversation's own state stands in when it is the head, as before,
     * and the empty state when it is not, so no setting of a later turn can steer an earlier branch.
     */
    private AssistantEngine.TurnBase baseAt(Conversation conversation, Long parentId, List<Message> all) {
        if (parentId == null) {
            return new AssistantEngine.TurnBase(null, List.of(), ConversationState.empty());
        }
        List<Message> path = ConversationTree.pathOf(all, parentId);
        if (path.isEmpty()) {
            return new AssistantEngine.TurnBase(null, List.of(), ConversationState.empty());
        }
        return new AssistantEngine.TurnBase(parentId, path, stateOf(path.getLast(), conversation, true));
    }

    /** The state after {@code message}: its own stored state, else as {@link #baseAt} says. */
    private static ConversationState stateOf(Message message, Conversation conversation, boolean headFallback) {
        if (message.getMeta() != null && message.getMeta().get(Message.STATE_AFTER) instanceof Map<?, ?> stored) {
            @SuppressWarnings("unchecked")
            Map<String, Object> state = (Map<String, Object>) stored;
            return ConversationState.from(state);
        }
        if (headFallback && message.getId().equals(conversation.getHeadMessageId())) {
            return ConversationState.from(conversation.getState());
        }
        return ConversationState.empty();
    }

    /** {@code meta} with the state after the message, which a later turn on any branch starts from (E3 plan §4). */
    private static Map<String, Object> withState(Map<String, Object> meta, ConversationState state) {
        Map<String, Object> all = new LinkedHashMap<>(meta == null ? Map.of() : meta);
        if (state != null) {
            all.put(Message.STATE_AFTER, state.toMap());
        }
        return all;
    }

    private MessageView storeTurn(long userId, Conversation conversation, Long parentId, String question, Instant askedAt, Reply reply,
            boolean branch) {
        return placed(conversation.getId(), tx.execute(status -> {
            Message asked = messages.save(Message.fromStudent(conversation.getId(), question, null, askedAt).follows(parentId));
            Message stored = messages.save(Message.fromAssistant(conversation.getId(), reply.text(), reply.grounding(),
                    withState(reply.meta(), reply.state()), reply.trace(), Instant.now()).follows(asked.getId()));
            moveHeadTo(userId, conversation.getId(), stored.getId(), reply.state(), branch);
            countGaps(reply);
            return stored;
        }));
    }

    /**
     * The stored answer as the screen sees it, with its place in the tree (its versions, whether it was stopped and whether it can be
     * written again): what the stream's last event and the plain reply carry, the same as the message list then shows.
     */
    private MessageView placed(long conversationId, Message stored) {
        Conversation conversation = conversations.findById(conversationId).orElseThrow(ConversationNotFoundException::new);
        return view(conversation).stream().filter(m -> m.messageId().equals(stored.getId())).findFirst()
                .orElseGet(() -> MessageView.of(stored, register));
    }

    /** Moves the head and the conversation's state; a new branch takes back what memory wrote from the old one (E3 plan §5.6 to §5.8). */
    private void moveHeadTo(long userId, long conversationId, Long head, ConversationState state, boolean branch) {
        Conversation current = conversations.findById(conversationId).orElseThrow(ConversationNotFoundException::new);
        current.moveHead(head);
        if (state != null) {
            current.changeState(state.toMap());
        }
        if (branch) {
            digest.pathChanged(userId, conversationId);
        }
    }

    private void countGaps(Reply reply) {
        if (Boolean.FALSE.equals(reply.meta().get("covered"))) {
            // item X3: a question the knowledge base did not cover, counted by the nearest category and nothing else
            gaps.add(GapLog.Kind.NOT_COVERED, reply.meta().get("nearest_category") instanceof String category ? category : GapLog.NONE,
                    reply.grounding() == null ? null : reply.grounding().kbVersion());
        }
        countWebSources(reply);
    }

    private void refuseOverLimit(long conversationId, long messageId) {
        ConversationTree tree = ConversationTree.ofMessages(messages.findByConversationIdOrderByIdAsc(conversationId));
        if (tree.siblings(messageId).size() >= maxVersions) {
            throw VersionRefusedException.tooMany(maxVersions);
        }
    }

    private void refuseWhileAnswering(long userId) {
        if (guard.stateOf(userId) != GenerationGuard.AnswerState.NONE) {
            throw new StudentBusyException();
        }
    }

    private Message inConversation(long conversationId, long messageId) {
        return messages.findById(messageId).filter(m -> m.getConversationId().equals(conversationId))
                .orElseThrow(() -> new VersionRefusedException(VersionRefusedException.NOT_HERE));
    }

    /** The caller's own guidance conversation; a practice session of version 1 can be read and no longer answered or changed. */
    private Conversation guidance(long userId, long conversationId) {
        Conversation conversation = owned(userId, conversationId);
        if (conversation.getKind() == Conversation.Kind.INTERVIEW) {
            throw new InterviewExceptions.Earlier();
        }
        return conversation;
    }

    /**
     * The web tier (v2 plan 6.6, "memory could add them"): each web page the answer cites adds one to the gap log under the nearest
     * knowledge-base category, by its public address, with no user and no text. An answer that searched the web and cited no page
     * is counted once with no address.
     */
    private void countWebSources(Reply reply) {
        Grounding grounding = reply.grounding();
        if (grounding == null || grounding.web().isEmpty()) {
            return;
        }
        String topic = reply.meta().get("nearest_category") instanceof String category ? category : GapLog.NONE;
        List<?> cited = reply.meta().get("web_citations") instanceof List<?> numbers ? numbers : List.of();
        if (cited.isEmpty()) {
            gaps.addWebSource(topic, grounding.kbVersion(), "");
            return;
        }
        for (Object number : cited) {
            grounding.web().stream().filter(source -> number instanceof Number n && source.number() == n.intValue()).findFirst()
                    .ifPresent(source -> gaps.addWebSource(topic, grounding.kbVersion(), source.url()));
        }
    }

    /**
     * The student's "helpful" or "not helpful" on one answer of their own conversation (item X3); {@code null} takes the vote back.
     * Only an answer built from passages or from the platform's data can be rated. A first "not helpful" adds one to the gap log
     * under the category of the document the answer leaned on first; changing it back takes that one off. The log keeps no user and
     * no text.
     *
     * @throws ConversationNotFoundException the conversation is not the caller's
     * @throws FeedbackNotAvailableException the message is not an answer of this conversation that can be rated
     */
    public Boolean rate(long userId, long conversationId, long messageId, Boolean helpful) {
        owned(userId, conversationId);
        return tx.execute(status -> {
            Message message = messages.findById(messageId)
                    .filter(m -> m.getConversationId().equals(conversationId) && m.getSender() == Message.Sender.ASSISTANT)
                    .orElseThrow(FeedbackNotAvailableException::new);
            Grounding grounding = message.getGrounding();
            if (grounding == null || (grounding.passages().isEmpty() && grounding.tools().isEmpty() && grounding.web().isEmpty())) {
                throw new FeedbackNotAvailableException();
            }
            Boolean before = message.getHelpful();
            message.rate(helpful);
            String topic = topicOf(grounding);
            if (Boolean.FALSE.equals(helpful) && !Boolean.FALSE.equals(before)) {
                gaps.add(GapLog.Kind.UNHELPFUL, topic, grounding.kbVersion());
            } else if (Boolean.FALSE.equals(before) && !Boolean.FALSE.equals(helpful)) {
                gaps.remove(GapLog.Kind.UNHELPFUL, topic, grounding.kbVersion());
            }
            return helpful;
        });
    }

    /** The category of the first document an answer was built from, else the tool that built it, else "none". */
    private String topicOf(Grounding grounding) {
        if (!grounding.documents().isEmpty()) {
            String category = register.category(grounding.documents().get(0));
            return category == null ? GapLog.NONE : category;
        }
        return grounding.tools().isEmpty() ? GapLog.NONE : grounding.tools().get(0).tool();
    }

    /** Throws {@link ConversationNotFoundException} unless the conversation is the caller's own. */
    public void requireOwned(long userId, long conversationId) {
        owned(userId, conversationId);
    }

    private Conversation owned(long userId, long conversationId) {
        return conversations.findByIdAndUserId(conversationId, userId).orElseThrow(ConversationNotFoundException::new);
    }
}
