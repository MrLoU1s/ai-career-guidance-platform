package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.AnswerCheck;
import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.llm.LlmCall;
import com.careerguidance.backend.llm.LlmUse;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.MoreRequest;
import com.careerguidance.backend.conversation.PassageNumbers;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.conversation.PromptBuilder.Prompt;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

/**
 * The writer the flows that keep their own prompts share (interview practice, item G3; a conversation about a CV review, item G4),
 * until Sprint 5 rebuilds them (v2 plan M-30, M-32). It sends a prompt the flow composed with {@link PromptBuilder}, under the
 * generation guard, as a call counted for the student, and checks the reply's passage markers against the numbers the prompt showed
 * (item T1; Decision 66). The guidance chat itself no longer comes through here: since Decision 92 it is {@link AssistantTurn}, with
 * the model choosing its tools; this was the guidance flow of FR-03 as Decision 64 built it.
 *
 * <p>Nothing about the question or the answer is logged.
 */
@Component
public class FlowWriter {

    private static final Logger log = LoggerFactory.getLogger(FlowWriter.class);

    private final RetrievalService retrieval;
    private final PromptBuilder prompts;
    private final GenerationClient generation;
    private final GenerationGuard guard;
    private final AssistantProperties settings;

    public FlowWriter(RetrievalService retrieval, PromptBuilder prompts, GenerationClient generation, GenerationGuard guard,
            AssistantProperties settings) {
        this.retrieval = retrieval;
        this.prompts = prompts;
        this.generation = generation;
        this.guard = guard;
        this.settings = settings;
    }

    /**
     * The answer to a question about the student's own CV review (item G4): the same grounded answer, with the review in the
     * prompt as data between [review] and [/review]. The passages are the caller's choice, since a question about a review
     * is not one the similarity threshold should judge.
     */
    Reply coach(TurnContext turn, Retrieval found, String reviewBlock) {
        return generateAnswer(turn, found, reviewBlock);
    }

    private Reply generateAnswer(TurnContext turn, Retrieval found, String reviewBlock) {
        Prompt prompt = prompts.composeWith(turn.question(), found.passages(), turn.history(), turn.stable(),
                retrieval.passagesByKey(prompts.carriedPassageKeys(turn.history())), reviewBlock);
        return answerTo(turn, prompt, Grounding.of(found), null);
    }

    /**
     * The answer to a prompt a flow composed itself (items G2 and G3 choose their own passages and send their own request): the
     * model's reply, generated under the guard, its markers checked against the numbers the prompt showed, and the grounding
     * record of what the answer was built from.
     *
     * @param retrieved the passages the prompt shows as this turn's own, as a grounding record
     * @param maxTokens the cap on the reply, or null for the usual answer's
     */
    Reply answerTo(TurnContext turn, Prompt prompt, Grounding retrieved, Integer maxTokens) {
        return replyOf(prompt, write(turn, prompt, maxTokens), retrieved);
    }

    /** The model's reply to a prompt, checked: generated under the guard, with its markers tested against the numbers shown. */
    AnswerCheck.Checked write(TurnContext turn, Prompt prompt, Integer maxTokens) {
        return write(turn, prompt, maxTokens, LlmUse.CHAT);
    }

    /** As above, for a call counted under {@code use} (an interview question is INTERVIEW, not CHAT). */
    AnswerCheck.Checked write(TurnContext turn, Prompt prompt, Integer maxTokens, LlmUse use) {
        long started = System.nanoTime();
        Generation generated = generate(turn.userId(), turn.listener(), prompt.messages(), maxTokens, use);
        AnswerCheck.Checked answer = AnswerCheck.check(generated, knownNumbers(prompt));
        log.info("Answer generated in {} ms: {} prompt tokens, {} generated, stop reason {}",
                (System.nanoTime() - started) / 1_000_000, generated.promptTokens(), generated.generatedTokens(),
                generated.doneReason());
        return answer;
    }

    /**
     * The model's reply to a prompt a flow composed, checked with the markers it may use (none, and every marker goes) and generated for
     * a student outside any turn context: a stronger version of an interview answer (Decision 83(e)) is neither a question nor a turn.
     */
    AnswerCheck.Checked writeFor(long userId, TurnListener listener, Prompt prompt, Integer maxTokens, Set<Integer> known,
            LlmUse use) {
        return AnswerCheck.check(generate(userId, listener, prompt.messages(), maxTokens, use), known);
    }

    /** A checked answer as the reply to store: its notes (the first passage number, the markers it kept) and its grounding. */
    Reply replyOf(Prompt prompt, AnswerCheck.Checked answer, Grounding retrieved) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        if (!retrieved.passages().isEmpty()) {
            meta.put(PassageNumbers.FIRST, prompt.firstNumber());
        }
        recordCitations(meta, prompt, answer);
        return new Reply(answer.text(), retrieved.withCarried(citedCarried(prompt, answer)), meta, null);
    }

    /** The markers a text may use in an answer to this prompt: the numbers it showed, or none when citations are off. */
    Set<Integer> numbersShownIn(Prompt prompt) {
        return knownNumbers(prompt);
    }

    private Generation generate(long userId, TurnListener listener, List<ChatMessage> messages, Integer maxTokens, LlmUse use) {
        return guard.generate(userId, () -> listener.status(TurnListener.Step.QUEUED), () -> {
            listener.status(TurnListener.Step.WRITING);
            return LlmCall.as(use, userId, () -> maxTokens == null ? generation.generate(messages, listener::delta)
                    : generation.generate(messages, listener::delta, maxTokens));
        });
    }

    /** The numbers a marker may use; with citations off, none, so every marker is taken out. */
    private Set<Integer> knownNumbers(Prompt prompt) {
        return settings.citations().enabled() ? prompt.known() : Set.of();
    }

    /** Each marker the answer kept, with its passage and whether that passage was this turn's or carried (Decision 66(d)). */
    private void recordCitations(Map<String, Object> meta, Prompt prompt, AnswerCheck.Checked answer) {
        if (!settings.citations().enabled()) {
            return;
        }
        List<Map<String, Object>> citations = new ArrayList<>();
        for (int number : answer.cited()) {
            Prompt.Shown shown = prompt.shown().get(number);
            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("n", number);
            citation.put("passage", shown.passage().passageId());
            citation.put("from", shown.current() ? "current" : "carried");
            citations.add(citation);
        }
        meta.put(MoreRequest.CITATIONS, citations);
        if (answer.removed() > 0) {
            meta.put("citations_removed", answer.removed());
        }
    }

    /** The passages of earlier turns that the answer cites, for the grounding record (Decision 66(e)). */
    private static List<Grounding.Passage> citedCarried(Prompt prompt, AnswerCheck.Checked answer) {
        List<Grounding.Passage> cited = new ArrayList<>();
        for (int number : answer.cited()) {
            Prompt.Shown shown = prompt.shown().get(number);
            if (!shown.current()) {
                cited.add(shown.passage());
            }
        }
        return cited;
    }
}
