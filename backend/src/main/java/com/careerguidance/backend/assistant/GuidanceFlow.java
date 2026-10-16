package com.careerguidance.backend.assistant;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.AnswerCheck;
import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

/**
 * The default flow, and FR-03 as it was built: retrieve; if nothing clears the threshold, the fixed not-covered reply
 * with an empty grounding record and no model call (G-e point 2); otherwise the grounded prompt, the model and the
 * sanity check (G-e point 6). Moved here unchanged by item B3 so the existing tests keep proving FR-03 while the
 * engine grows around it.
 *
 * <p>Nothing about the question or the answer is logged.
 */
@Component
public class GuidanceFlow implements Flow {

    private static final Logger log = LoggerFactory.getLogger(GuidanceFlow.class);

    private final RetrievalService retrieval;
    private final NotCoveredReply notCovered;
    private final PromptBuilder prompts;
    private final GenerationClient generation;
    private final GenerationGuard guard;

    public GuidanceFlow(RetrievalService retrieval, NotCoveredReply notCovered, PromptBuilder prompts,
            GenerationClient generation, GenerationGuard guard) {
        this.retrieval = retrieval;
        this.notCovered = notCovered;
        this.prompts = prompts;
        this.generation = generation;
        this.guard = guard;
    }

    @Override
    public String name() {
        return "guidance";
    }

    @Override
    public Reply handle(TurnContext turn) {
        Retrieval found = retrieval.retrieve(turn.question(), previousQuestion(turn.history()));
        if (!found.covered()) {
            log.info("Question not covered: no passage cleared the threshold; no model call made");
            return new Reply(notCovered.text(), new Grounding(found.kbVersion(), List.of()));
        }
        long started = System.nanoTime();
        Generation generated = guard.generate(turn.userId(),
                () -> generation.generate(prompts.build(turn.question(), found.passages(), turn.history())));
        String answer = AnswerCheck.accept(generated);
        log.info("Answer generated in {} ms: {} prompt tokens, {} generated, stop reason {}, {} passages",
                (System.nanoTime() - started) / 1_000_000, generated.promptTokens(), generated.generatedTokens(),
                generated.doneReason(), found.passages().size());
        return new Reply(answer, Grounding.of(found));
    }

    private static String previousQuestion(List<Message> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).getSender() == Message.Sender.STUDENT) {
                return history.get(i).getContent();
            }
        }
        return null;
    }
}
