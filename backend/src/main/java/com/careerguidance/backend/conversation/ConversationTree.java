package com.careerguidance.backend.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A conversation's messages as a tree (E3; {@code e3-conversation-branches-plan.md} §4; Decision 100(i)). Each message follows its
 * parent; two messages with the same parent are versions of each other; the conversation's head is the last message of the path the
 * student is looking at. Ids grow along every path, because a message is always stored after the one it follows, so a path read root
 * first is also in id order.
 *
 * <p>Built from a conversation's messages in memory: a conversation holds at most a few hundred, and every reader already loaded them
 * all. A pure value, so its rules are tested without a database.
 */
public final class ConversationTree {

    /** One message's place in the tree. */
    public record Node(long id, Long parentId) {
    }

    /** A message's place among its versions: {@code index} from 1 of {@code count}; the ids either side, or null. */
    public record Versions(int index, int count, Long previous, Long next) {
    }

    private final Map<Long, Node> nodes = new LinkedHashMap<>();
    private final Map<Long, List<Long>> children = new HashMap<>();
    private final List<Long> roots = new ArrayList<>();

    private ConversationTree(List<Node> all) {
        List<Node> sorted = new ArrayList<>(all);
        sorted.sort((a, b) -> Long.compare(a.id(), b.id()));
        for (Node node : sorted) {
            nodes.put(node.id(), node);
        }
        for (Node node : sorted) {
            if (node.parentId() == null || !nodes.containsKey(node.parentId())) {
                roots.add(node.id());
            } else {
                children.computeIfAbsent(node.parentId(), k -> new ArrayList<>()).add(node.id());
            }
        }
    }

    public static ConversationTree of(List<Node> nodes) {
        return new ConversationTree(nodes);
    }

    /**
     * The tree of a conversation's messages. Messages none of which records a parent are a conversation of one line, as every
     * conversation was before V27 (whose migration fills the parents): each follows the one before it. A real tree never has more
     * than one message and no parent at all, since every question is stored with its answer.
     */
    public static ConversationTree ofMessages(List<Message> messages) {
        boolean noParents = messages.size() > 1 && messages.stream().allMatch(m -> m.getParentMessageId() == null);
        if (noParents) {
            List<Message> inOrder = new ArrayList<>(messages);
            inOrder.sort((a, b) -> Long.compare(a.getId(), b.getId()));
            List<Node> chain = new ArrayList<>();
            Long previous = null;
            for (Message message : inOrder) {
                chain.add(new Node(message.getId(), previous));
                previous = message.getId();
            }
            return new ConversationTree(chain);
        }
        return new ConversationTree(messages.stream().map(m -> new Node(m.getId(), m.getParentMessageId())).toList());
    }

    public boolean contains(Long id) {
        return id != null && nodes.containsKey(id);
    }

    /** The ids from the root down to {@code head}, head last; empty for a null or unknown head. */
    public List<Long> path(Long head) {
        if (!contains(head)) {
            return List.of();
        }
        List<Long> path = new ArrayList<>();
        Long current = head;
        while (current != null && nodes.containsKey(current) && path.size() <= nodes.size()) {
            path.add(current);
            current = nodes.get(current).parentId();
        }
        Collections.reverse(path);
        return path;
    }

    /** The messages of {@code all} that lie on the path to {@code head}, root first. */
    public static List<Message> pathOf(List<Message> all, Long head) {
        List<Long> ids = ofMessages(all).path(head);
        Map<Long, Message> byId = new HashMap<>();
        all.forEach(m -> byId.put(m.getId(), m));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /** The path to the newest message: for a conversation of one branch, the whole conversation. */
    public static List<Message> newestPath(List<Message> all) {
        return all.isEmpty() ? List.of() : pathOf(all, all.stream().mapToLong(Message::getId).max().getAsLong());
    }

    /** The versions of {@code id}, itself included, oldest first: the messages with its parent. */
    public List<Long> siblings(long id) {
        Node node = nodes.get(id);
        if (node == null) {
            return List.of();
        }
        if (node.parentId() == null || !nodes.containsKey(node.parentId())) {
            return List.copyOf(roots);
        }
        return List.copyOf(children.getOrDefault(node.parentId(), List.of()));
    }

    public Versions versions(long id) {
        List<Long> siblings = siblings(id);
        int at = siblings.indexOf(id);
        return new Versions(at + 1, siblings.size(), at > 0 ? siblings.get(at - 1) : null,
                at >= 0 && at < siblings.size() - 1 ? siblings.get(at + 1) : null);
    }

    /** The branch under {@code id} as the student left it: from it, the newest child at each step, down to a message with none. */
    public Long newestLeafUnder(long id) {
        Long current = id;
        int steps = 0;
        while (steps++ <= nodes.size()) {
            List<Long> under = children.get(current);
            if (under == null || under.isEmpty()) {
                return current;
            }
            current = under.getLast();
        }
        return current;
    }

    public Long parentOf(long id) {
        Node node = nodes.get(id);
        return node == null ? null : node.parentId();
    }
}
