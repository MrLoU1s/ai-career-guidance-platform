package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.assistant.EntityLinker.Career;

/**
 * Entity linking (item U2): careers by title or another name in any plural or case, places like "the second one" resolved
 * against the careers last listed, skills and qualification levels. Plain text, no encoder.
 */
class EntityLinkerTest {

    private final EntityLinker linker = new EntityLinker(List.of(
            new Career("C001", "Software Engineer", List.of("software developer", "programmer")),
            new Career("C014", "Actuary", List.of("actuarial science")),
            new Career("C008", "Financial and Investment Adviser", List.of("financial advisor")),
            new Career("C018", "Medical Practitioner", List.of("doctor")),
            new Career("C003", "Nurse", List.of("nursing"))),
            List.of("Critical Thinking", "Programming", "Mathematics"));

    private static final List<String> LISTED = List.of("C014", "C003", "C001");

    @Test
    void aCareerIsFoundByTitleByAnotherNameAndInAPlural() {
        assertThat(linker.link("What does an Actuary do?", List.of()).namedCareerIds()).containsExactly("C014");
        assertThat(linker.link("How do I become a doctor?", List.of()).namedCareerIds()).containsExactly("C018");
        assertThat(linker.link("Is actuarial science hard?", List.of()).namedCareerIds()).containsExactly("C014");
        assertThat(linker.link("Do actuaries and nurses work shifts?", List.of()).namedCareerIds())
                .as("in the order they are named").containsExactly("C014", "C003");
        assertThat(linker.link("financial and investment advisers", List.of()).namedCareerIds()).containsExactly("C008");
    }

    @Test
    void aNameIsMatchedAsWholeWordsOnly() {
        assertThat(linker.link("My nursery is nearby, and nursing homes too", List.of()).namedCareerIds())
                .containsExactly("C003");
        assertThat(linker.link("Which programmes are best?", List.of()).namedCareerIds()).isEmpty();
        assertThat(linker.link("An actuarial table", List.of()).namedCareerIds()).isEmpty();
    }

    @Test
    void aPlaceWordPointsAtTheCareersLastListed() {
        assertThat(linker.link("Tell me about the second one", LISTED).ordinalCareerIds()).containsExactly("C003");
        assertThat(linker.link("What about the 3rd career?", LISTED).ordinalCareerIds()).containsExactly("C001");
        assertThat(linker.link("And the last one?", LISTED).ordinalCareerIds()).containsExactly("C001");
        assertThat(linker.link("Explain the first to me", LISTED).ordinalCareerIds()).containsExactly("C014");
        assertThat(linker.link("Compare the first two", LISTED).ordinalCareerIds()).containsExactly("C014", "C003");
        assertThat(linker.link("Compare both", LISTED).ordinalCareerIds()).containsExactly("C014", "C003");
        assertThat(linker.link("option 2 please", LISTED).ordinalCareerIds()).containsExactly("C003");
    }

    @Test
    void aPlaceWordIsNothingWhenNothingWasListedOrItIsOrdinaryEnglish() {
        assertThat(linker.link("Tell me about the second one", List.of()).ordinalCareerIds()).isEmpty();
        assertThat(linker.link("What goes on my first CV?", LISTED).ordinalCareerIds()).isEmpty();
        assertThat(linker.link("What did we say the last time?", LISTED).ordinalCareerIds()).isEmpty();
        assertThat(linker.link("Tell me about the fifth one", LISTED).ordinalCareerIds())
                .as("there is no fifth").isEmpty();
    }

    @Test
    void careersNamedAndCareersPointedAtAreBothAvailableNamedFirst() {
        Entities entities = linker.link("How is a nurse different from the first one?", LISTED);

        assertThat(entities.namedCareerIds()).containsExactly("C003");
        assertThat(entities.careerIds()).containsExactly("C003", "C014");
        assertThat(entities.namesCareer()).isTrue();
    }

    @Test
    void skillsAndQualificationLevelsAreFound() {
        Entities entities = linker.link("I am good at programming and critical thinking, what is KNQF level 6 or level 7?",
                List.of());

        assertThat(entities.skills()).containsExactly("Critical Thinking", "Programming");
        assertThat(entities.knqfLevels()).containsExactly(6, 7);
        assertThat(linker.link("level 14", List.of()).knqfLevels()).as("the framework has ten levels").isEmpty();
    }

    @Test
    void ConversationStateKeepsTheFocusAcrossTurnsAndRoundTripsThroughItsStoredForm() {
        ConversationState state = ConversationState.empty()
                .withListed(LISTED)
                .after(linker.link("Tell me about the second one", LISTED), Intent.CAREER_FACTS);

        assertThat(state.focusCareerId()).isEqualTo("C003");
        assertThat(state.lastIntent()).isEqualTo("CAREER_FACTS");
        assertThat(state.after(Entities.NONE, Intent.ASK).focusCareerId()).as("no career named: focus stays")
                .isEqualTo("C003");
        assertThat(ConversationState.from(state.toMap())).isEqualTo(state);
        assertThat(ConversationState.from(java.util.Map.of())).isEqualTo(ConversationState.empty());
        assertThat(ConversationState.from(java.util.Map.of("focus", "C001", "unexpected", 5)).focusCareerId())
                .isEqualTo("C001");
    }
}
