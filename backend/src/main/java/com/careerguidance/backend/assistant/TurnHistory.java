package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MoreRequest;
import com.careerguidance.backend.conversation.PassageNumbers;
import com.careerguidance.backend.conversation.PromptBuilder;

/**
 * The earlier turns of a guidance conversation as the model is shown them (v2 plan 6.5 step 2; Decision 92(c)). Each turn is
 * replayed exactly as it was sent: the student's message, the tool rounds its answer was built with (from {@code messages.trace})
 * and the answer. So each prompt extends the last one and the provider's cache serves the earlier part at 2% of the price (M-10),
 * and a clarification can be answered from passages the model already read, with no new search.
 *
 * <p>The turns are kept within a token budget ({@code app.assistant.prompt.history-tokens}). When the conversation grows past it,
 * the oldest turns go together, down to {@code keep-after-drop} of the budget, so the start of the prompt changes only once in a
 * while, not every turn; the turns dropped are covered by a summary (item M1), when the student's memory switch allows one. The
 * window is worked out from the stored messages alone, the same way every time, so two turns agree on where it starts.
 *
 * <p>A turn whose answer the platform composed from the student's interest result ({@link PromptBuilder#WITHHELD}) is left out,
 * as Decision 83(c) still says until Sprint 4. A turn stored before this version has no trace and is shown as its question and
 * answer alone; its markers then point at nothing shown, so the check takes out any the model repeats.
 */
public final class TurnHistory {

    /** About how many characters a token is, rounded down so the estimate errs high; the budget is a setting, not a measurement. */
    static final double CHARS_PER_TOKEN = 3.5;

    /**
     * The history to show the model.
     *
     * @param messages the chat-completions messages of the kept turns, oldest first
     * @param droppedExchanges how many of the conversation's earliest exchanges are left out (the summary covers them)
     * @param shownPassages the knowledge-base passages the kept turns showed, by number: a marker the answer may repeat
     * @param shownWeb the web pages the kept turns showed, by number
     * @param nextPassage the number this turn's first passage takes
     * @param nextWeb the number this turn's first web page takes
     */
    public record Window(List<Map<String, Object>> messages, int droppedExchanges, Map<Integer, Grounding.Passage> shownPassages,
            Map<Integer, Grounding.WebSource> shownWeb, int nextPassage, int nextWeb) {
    }

    private TurnHistory() {
    }

    /** One stored exchange: the student's message and the reply to it (an opening message counts as a reply to nothing). */
    private record Exchange(Message asked, Message answer) {
    }

    /**
     * @param history the conversation's stored messages, oldest first
     * @param budgetTokens the most the kept turns may take, estimated
     * @param keepAfterDrop the share of the budget the kept turns are cut down to when they pass it
     */
    public static Window of(List<Message> history, int budgetTokens, double keepAfterDrop) {
        List<Exchange> exchanges = exchanges(history);
        List<Integer> sizes = exchanges.stream().map(TurnHistory::estimate).toList();
        int start = windowStart(sizes, budgetTokens, keepAfterDrop);
        List<Map<String, Object>> messages = new ArrayList<>();
        Map<Integer, Grounding.Passage> passages = new LinkedHashMap<>();
        Map<Integer, Grounding.WebSource> web = new LinkedHashMap<>();
        for (int i = start; i < exchanges.size(); i++) {
            Exchange exchange = exchanges.get(i);
            if (withheld(exchange.answer())) {
                continue;
            }
            if (exchange.asked() != null) {
                messages.add(message("user", studentText(exchange.asked())));
            }
            Message answer = exchange.answer();
            if (answer != null) {
                if (answer.getTrace() != null) {
                    for (Map<String, Object> round : answer.getTrace()) {
                        appendRound(messages, round);
                    }
                    shown(answer, passages, web);
                }
                messages.add(message("assistant", answer.getContent()));
            }
        }
        // a conversation that opened with the assistant's message holds it before any exchange; it is shown if it is kept
        return new Window(messages, droppedExchanges(exchanges, start), passages, web, PassageNumbers.next(history),
                nextWebNumber(history));
    }

    /**
     * Where the kept turns start: walking from the oldest, each time the total passes the budget, the oldest turns go until the
     * total is at most {@code keepAfterDrop} of it. The newest turn is always kept.
     */
    static int windowStart(List<Integer> sizes, int budgetTokens, double keepAfterDrop) {
        int start = 0;
        long total = 0;
        long floor = Math.round(budgetTokens * keepAfterDrop);
        for (int i = 0; i < sizes.size(); i++) {
            total += sizes.get(i);
            if (total > budgetTokens) {
                while (start < i && total > floor) {
                    total -= sizes.get(start);
                    start++;
                }
            }
        }
        return start;
    }

    private static int droppedExchanges(List<Exchange> exchanges, int start) {
        int dropped = 0;
        for (int i = 0; i < start; i++) {
            if (exchanges.get(i).asked() != null) {
                dropped++;
            }
        }
        return dropped;
    }

    /** The stored messages as exchanges; an assistant message with no student message before it stands alone. */
    private static List<Exchange> exchanges(List<Message> history) {
        List<Exchange> exchanges = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            Message message = history.get(i);
            if (message.getSender() == Message.Sender.STUDENT) {
                Message answer = i + 1 < history.size() && history.get(i + 1).getSender() == Message.Sender.ASSISTANT
                        ? history.get(i + 1) : null;
                exchanges.add(new Exchange(message, answer));
                if (answer != null) {
                    i++;
                }
            } else {
                exchanges.add(new Exchange(null, message));
            }
        }
        return exchanges;
    }

    private static int estimate(Exchange exchange) {
        long chars = 0;
        if (exchange.asked() != null) {
            chars += exchange.asked().getContent().length();
        }
        if (exchange.answer() != null) {
            chars += exchange.answer().getContent().length();
            if (exchange.answer().getTrace() != null) {
                chars += String.valueOf(exchange.answer().getTrace()).length();
            }
        }
        return (int) Math.ceil(chars / CHARS_PER_TOKEN) + 8;
    }

    /** The student's words as the model is shown them: the platform's tags taken out, and a button's press as its own words. */
    static String studentText(Message asked) {
        if (MoreRequest.isMoreMessage(asked)) {
            return MoreRequest.QUESTION;
        }
        return InputScreen.neutralise(asked.getContent());
    }

    private static boolean withheld(Message answer) {
        return answer != null && answer.getMeta() != null && Boolean.TRUE.equals(answer.getMeta().get(PromptBuilder.WITHHELD));
    }

    /** A stored round, as the provider expects it: the assistant's tool calls, then one tool message for each. */
    @SuppressWarnings("unchecked")
    private static void appendRound(List<Map<String, Object>> messages, Map<String, Object> round) {
        if (!(round.get("calls") instanceof List<?> calls) || calls.isEmpty()) {
            return;
        }
        List<Map<String, Object>> toolCalls = new ArrayList<>();
        List<Map<String, Object>> results = new ArrayList<>();
        for (Object entry : calls) {
            if (!(entry instanceof Map<?, ?> call)) {
                continue;
            }
            Map<String, Object> stored = (Map<String, Object>) call;
            String id = String.valueOf(stored.get("id"));
            toolCalls.add(toolCall(id, String.valueOf(stored.get("name")), String.valueOf(stored.getOrDefault("arguments", "{}"))));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("role", "tool");
            result.put("tool_call_id", id);
            result.put("content", String.valueOf(stored.getOrDefault("result", "")));
            results.add(result);
        }
        Map<String, Object> assistant = new LinkedHashMap<>();
        assistant.put("role", "assistant");
        String said = round.get("content") instanceof String text ? text : "";
        assistant.put("content", said);
        assistant.put("tool_calls", toolCalls);
        messages.add(assistant);
        messages.addAll(results);
    }

    /** A tool call as the provider's chat-completions format writes it. */
    static Map<String, Object> toolCall(String id, String name, String arguments) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("arguments", arguments);
        Map<String, Object> call = new LinkedHashMap<>();
        call.put("id", id);
        call.put("type", "function");
        call.put("function", function);
        return call;
    }

    static Map<String, Object> message(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", role);
        message.put("content", content == null ? "" : content);
        return message;
    }

    /** The numbers an answer's tools showed, so a later answer may cite them again. */
    private static void shown(Message answer, Map<Integer, Grounding.Passage> passages, Map<Integer, Grounding.WebSource> web) {
        Grounding grounding = answer.getGrounding();
        if (grounding == null) {
            return;
        }
        int first = answer.getMeta() != null && answer.getMeta().get(PassageNumbers.FIRST) instanceof Number number
                ? number.intValue() : 1;
        for (Grounding.Passage passage : grounding.retrieved()) {
            passages.put(first + passage.rank() - 1, passage);
        }
        for (Grounding.WebSource source : grounding.web()) {
            web.put(source.number(), source);
        }
    }

    /** The number the next web page takes: one more than any shown in the conversation. */
    static int nextWebNumber(List<Message> history) {
        int highest = 0;
        for (Message message : history) {
            if (message.getGrounding() != null) {
                for (Grounding.WebSource source : message.getGrounding().web()) {
                    highest = Math.max(highest, source.number());
                }
            }
        }
        return highest + 1;
    }
}
