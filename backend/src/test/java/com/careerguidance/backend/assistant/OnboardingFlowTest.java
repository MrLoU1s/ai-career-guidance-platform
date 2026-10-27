package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G1 led by the model (Decision 95(f)): the fixed first question, the instructions the model leads with from the first answer,
 * the turn after which it is told to wrap up, a stop that needs no model, and the rule that the flow ends once a profile card is
 * offered and not before. The model's own turn is the guidance turn's, tested there.
 */
class OnboardingFlowTest {

    private final OnboardingFlow flow = new OnboardingFlow(RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build()));

    private static ConversationState at(String step) {
        return ConversationState.empty().inFlow(OnboardingFlow.NAME, step, null);
    }

    @SuppressWarnings("unchecked")
    static List<String> buttons(Reply reply) {
        return ((List<Map<String, Object>>) reply.meta().get("actions")).stream().map(a -> (String) a.get("label")).toList();
    }

    /** A reply as the guidance turn would give it, with its own buttons and these cards. */
    static Reply led(ConversationState state, List<Map<String, Object>> cards) {
        Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("actions", List.of(NextStep.say("What skills do employers want?").toMap()));
        if (!cards.isEmpty()) {
            meta.put("cards", cards);
        }
        return new Reply("Thanks. What are you good at?", new Grounding("v", List.of()), meta, state);
    }

    @Test
    void itBeginsByAskingForTheProgrammeWithAStopButtonAndHandsTheNextMessageToTheModel() {
        Reply opening = flow.begin(ConversationState.empty());

        assertThat(opening.text()).isEqualTo(OnboardingFlow.OPENING).contains("Nothing is saved until you press Add");
        assertThat(buttons(opening)).containsExactly(OnboardingFlow.STOP);
        assertThat(opening.state().flow()).isEqualTo(OnboardingFlow.NAME);
        assertThat(flow.lead(opening.state(), "BSc Computer Science")).isEqualTo(OnboardingFlow.LEAD);
    }

    @Test
    void theModelIsToldToOfferTheCardsAfterSixMessagesAndAStopNeedsNoModel() {
        assertThat(flow.lead(at("5"), "I like maths")).doesNotContain(OnboardingFlow.WRAP_UP.strip());
        assertThat(flow.lead(at("6"), "I like maths")).endsWith(OnboardingFlow.WRAP_UP);
        assertThat(flow.lead(at("2"), "Stop setting up my profile")).isNull();
        assertThat(flow.lead(at("2"), "stop.")).isNull();
    }

    @Test
    void aStopLeavesTheFlowWithFixedWords() {
        TurnContext turn = new TurnContext(7L, 1L, "stop", List.of(), at("2"), List.of(), null, TurnListener.NONE);

        Reply stopped = flow.handle(turn);

        assertThat(stopped.text()).isEqualTo(OnboardingFlow.STOPPED);
        assertThat(stopped.state().flow()).isEqualTo(ConversationState.GUIDANCE);
    }

    @Test
    void aLedReplyWithNoProfileCardStaysInTheFlowWithItsCountRaisedAndAStopButtonAfterTheModelsOwn() {
        Reply after = flow.afterLed(led(at("2"), List.of()));

        assertThat(after.state().flow()).isEqualTo(OnboardingFlow.NAME);
        assertThat(after.state().step()).isEqualTo("3");
        assertThat(buttons(after)).containsExactly("What skills do employers want?", OnboardingFlow.STOP);
    }

    @Test
    void aProfileCardEndsTheFlowAndARememberCardDoesNot() {
        Map<String, Object> skills = Map.of("type", Card.CONFIRM, "action", Proposals.ADD_SKILLS, "skills", List.of("Python"));
        Map<String, Object> remember = Map.of("type", Card.CONFIRM, "action", "REMEMBER", "note", "Lives in Kisumu");

        Reply ended = flow.afterLed(led(at("3"), List.of(skills)));
        Reply goesOn = flow.afterLed(led(at("3"), List.of(remember)));

        assertThat(ended.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(ended.state().endedFlow()).isEqualTo(OnboardingFlow.NAME);
        assertThat(buttons(ended)).doesNotContain(OnboardingFlow.STOP);
        assertThat(goesOn.state().flow()).isEqualTo(OnboardingFlow.NAME);
    }

    @Test
    void theInstructionsAskForOneQuestionAtATimeAndTheCardsAndNeverSaySomethingIsSaved() {
        assertThat(OnboardingFlow.LEAD).contains("one short question at a time").contains("propose_profile_change")
                .contains("added only when they press Add").contains("Do not search or list careers");
    }
}
