package com.careerguidance.backend.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The guidance turn's model, stubbed (AGENTS.md section 8: no test calls Fireworks). It counts its rounds, records what each was
 * sent and which tools were offered, and answers by {@link #behaviour}. The default searches the knowledge base for the student's
 * message, then answers citing the first passage: the shape of an ordinary covered question. Text is handed to the listener in
 * one piece, as a stream of one.
 */
public class StubChatModel implements ChatModel {

    public final AtomicInteger calls = new AtomicInteger();
    public final List<List<Map<String, Object>>> prompts = Collections.synchronizedList(new ArrayList<>());
    public final List<List<Map<String, Object>>> offered = Collections.synchronizedList(new ArrayList<>());
    public volatile Function<List<Map<String, Object>>, Round> behaviour = StubChatModel::searchThenAnswer;

    /** Searches for the latest user message, then answers "Start with your contact details [1]." */
    public static Round searchThenAnswer(List<Map<String, Object>> messages) {
        Map<String, Object> last = messages.getLast();
        if ("user".equals(last.get("role"))) {
            return Round.calls(search(String.valueOf(last.get("content"))));
        }
        return Round.answer("Start with your contact details [1].");
    }

    /** A call of search_knowledge_base for {@code query}. */
    public static ToolCall search(String query) {
        return call("c-search", "search_knowledge_base", "{\"query\": \"" + query.replace("\"", "'") + "\"}");
    }

    public static ToolCall call(String id, String name, String arguments) {
        return new ToolCall(id, name, arguments);
    }

    /** A behaviour that plays the rounds in order, one a call, and then answers "Done." for ever. */
    public static Function<List<Map<String, Object>>, Round> script(Round... rounds) {
        AtomicInteger next = new AtomicInteger();
        return messages -> {
            int at = next.getAndIncrement();
            return at < rounds.length ? rounds[at] : Round.answer("Done.");
        };
    }

    /** The system message of the latest round. */
    public String lastSystem() {
        return String.valueOf(prompts.getLast().getFirst().get("content"));
    }

    /** The content of every tool message the latest round was sent, joined. */
    public String lastToolResults() {
        StringBuilder text = new StringBuilder();
        for (Map<String, Object> message : prompts.getLast()) {
            if ("tool".equals(message.get("role"))) {
                text.append(message.get("content")).append('\n');
            }
        }
        return text.toString();
    }

    public void reset() {
        calls.set(0);
        prompts.clear();
        offered.clear();
        behaviour = StubChatModel::searchThenAnswer;
    }

    @Override
    public Round round(List<Map<String, Object>> messages, List<Map<String, Object>> tools, int maxTokens, Consumer<String> onDelta) {
        calls.incrementAndGet();
        prompts.add(List.copyOf(messages));
        offered.add(tools == null ? List.of() : List.copyOf(tools));
        Round round = behaviour.apply(messages);
        if (!round.content().isEmpty()) {
            onDelta.accept(round.content());
        }
        return round;
    }
}
