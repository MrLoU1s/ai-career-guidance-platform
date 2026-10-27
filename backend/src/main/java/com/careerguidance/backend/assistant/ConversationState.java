package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the assistant carries from one turn of a conversation to the next (design record, item U3): the career in focus,
 * the careers it last listed (so "the second one" means something), the goal, the flow and its step, the last
 * intent, which of the student's notes this conversation's prompt carries (item M3), and the flow it last finished (so a vague
 * "what should I do now?" is answered rather than starting that flow again: where-to-start plan, Phase 1). Kept in {@code conversations.state},
 * in PostgreSQL, because losing it at a restart would be a bug (design record 3.6). It holds identifiers and names of the
 * platform's own flows, never the student's words: the notes are named by identifier, never copied (Decision 80(e)).
 *
 * @param focusCareerId the career the conversation is about, or null
 * @param listedCareerIds the careers last listed to the student, in the order listed
 * @param goal what the student is trying to achieve, once a flow has asked (item G2), or null
 * @param flow the flow the conversation is in; {@code guidance} by default
 * @param step the step of that flow, or null
 * @param lastIntent the previous message's intent, as version 1 recorded it; version 2 records none (Decision 92(j))
 * @param memoryIds the notes chosen for this conversation's prompt at its first turn with memory on, in the order they are
 *        shown; null until they are chosen, empty when there were none (Decision 80(e))
 * @param endedFlow the flow the conversation last left, finished or stopped, until it enters a flow again; null if none
 * @param recapFrom the earlier conversation whose summary this conversation's prompt carries, chosen with the items (v2 plan 6.9;
 *        Decision 93); null for none. An identifier, never the summary's text
 */
public record ConversationState(String focusCareerId, List<String> listedCareerIds, String goal, String flow,
        String step, String lastIntent, List<Long> memoryIds, String endedFlow, Long recapFrom) {

    public static final String GUIDANCE = "guidance";

    public ConversationState {
        listedCareerIds = listedCareerIds == null ? List.of() : List.copyOf(listedCareerIds);
        flow = flow == null ? GUIDANCE : flow;
        memoryIds = memoryIds == null ? null : List.copyOf(memoryIds);
    }

    /** A state that carries no earlier conversation's summary. */
    public ConversationState(String focusCareerId, List<String> listedCareerIds, String goal, String flow, String step,
            String lastIntent, List<Long> memoryIds, String endedFlow) {
        this(focusCareerId, listedCareerIds, goal, flow, step, lastIntent, memoryIds, endedFlow, null);
    }

    /** A state that has finished no flow. */
    public ConversationState(String focusCareerId, List<String> listedCareerIds, String goal, String flow, String step,
            String lastIntent, List<Long> memoryIds) {
        this(focusCareerId, listedCareerIds, goal, flow, step, lastIntent, memoryIds, null);
    }

    /** A state whose notes are not chosen yet. */
    public ConversationState(String focusCareerId, List<String> listedCareerIds, String goal, String flow, String step,
            String lastIntent) {
        this(focusCareerId, listedCareerIds, goal, flow, step, lastIntent, null);
    }

    public static ConversationState empty() {
        return new ConversationState(null, List.of(), null, GUIDANCE, null, null, null, null, null);
    }

    /** Reads the stored map; a missing key, or a stored value of an unexpected kind, reads as empty. */
    public static ConversationState from(Map<String, Object> stored) {
        if (stored == null || stored.isEmpty()) {
            return empty();
        }
        List<String> listed = new ArrayList<>();
        if (stored.get("listed") instanceof List<?> list) {
            list.forEach(item -> listed.add(String.valueOf(item)));
        }
        List<Long> memory = null;
        if (stored.get("memory") instanceof List<?> list) {
            memory = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Number number) {
                    memory.add(number.longValue());
                }
            }
        }
        Long recap = stored.get("recap") instanceof Number number ? number.longValue() : null;
        return new ConversationState(text(stored.get("focus")), listed, text(stored.get("goal")),
                text(stored.get("flow")), text(stored.get("step")), text(stored.get("last_intent")), memory,
                text(stored.get("ended")), recap);
    }

    /** The map stored in {@code conversations.state}; absent values are left out. */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        if (focusCareerId != null) {
            map.put("focus", focusCareerId);
        }
        if (!listedCareerIds.isEmpty()) {
            map.put("listed", listedCareerIds);
        }
        if (goal != null) {
            map.put("goal", goal);
        }
        map.put("flow", flow);
        if (step != null) {
            map.put("step", step);
        }
        if (lastIntent != null) {
            map.put("last_intent", lastIntent);
        }
        if (memoryIds != null) {
            map.put("memory", memoryIds);
        }
        if (endedFlow != null) {
            map.put("ended", endedFlow);
        }
        if (recapFrom != null) {
            map.put("recap", recapFrom);
        }
        return map;
    }

    /** The state with another career in focus (a tool read it: Decision 92(b)). */
    public ConversationState withFocus(String careerId) {
        return new ConversationState(careerId, listedCareerIds, goal, flow, step, lastIntent, memoryIds, endedFlow, recapFrom);
    }

    /** The state of a conversation that has entered a flow (items G1, G2, G4) at the given step. */
    public ConversationState inFlow(String newFlow, String newStep, String newGoal) {
        return new ConversationState(focusCareerId, listedCareerIds, newGoal, newFlow, newStep, lastIntent, memoryIds, null,
                recapFrom);
    }

    /** The state of a conversation that has left its flow and is guidance again, remembering which flow it left. */
    public ConversationState leaveFlow() {
        return new ConversationState(focusCareerId, listedCareerIds, null, GUIDANCE, null, lastIntent, memoryIds,
                GUIDANCE.equals(flow) ? endedFlow : flow, recapFrom);
    }

    /**
     * The state of a conversation that left a flow without finishing it, or being asked to stop: guidance again, and no flow
     * remembered as finished, so a later "what now?" does not say the student finished what they only began (Decision 83(g)(1)).
     */
    public ConversationState abandonFlow() {
        return new ConversationState(focusCareerId, listedCareerIds, null, GUIDANCE, null, lastIntent, memoryIds, null,
                recapFrom);
    }

    public ConversationState withListed(List<String> careerIds) {
        return new ConversationState(focusCareerId, careerIds, goal, flow, step, lastIntent, memoryIds, endedFlow, recapFrom);
    }

    /** The state with this conversation's items chosen (Decision 80(e)), and no earlier conversation's summary. */
    public ConversationState withMemory(List<Long> ids) {
        return withMemory(ids, null);
    }

    /** The state with this conversation's items and the earlier conversation whose summary it carries chosen (Decision 93). */
    public ConversationState withMemory(List<Long> ids, Long recap) {
        return new ConversationState(focusCareerId, listedCareerIds, goal, flow, step, lastIntent, ids, endedFlow, recap);
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
