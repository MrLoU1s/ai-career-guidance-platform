package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.ChatModel;
import com.careerguidance.backend.recommendation.CareerDirections;
import com.careerguidance.backend.recommendation.CareerDirections.Direction;
import com.careerguidance.backend.recommendation.CareerDirections.Directions;

/**
 * Decision 150: a button that starts CV coaching or interview practice accepts a direction beyond the catalogue as its target, and only
 * one of the turn's own student's directions (AGENTS.md section 8: tools act only on the caller). The button carries the direction's
 * title, which the screen hands to the flow in router state as a direction's tiles on Careers do.
 */
class DirectionToolsTest {

    private static final long STUDENT = 1;
    private static final long ANOTHER = 2;

    private CareerDirections directions;
    private AssistantToolbox toolbox;

    private static Directions of(String... titles) {
        return new Directions(java.util.Arrays.stream(titles).map(t -> new Direction(t, "Why.", "How.", List.of())).toList(),
                CareerDirections.NOTICE, null, true);
    }

    @BeforeEach
    void setUp() {
        directions = mock(CareerDirections.class);
        when(directions.stored(STUDENT)).thenReturn(Optional.of(of("Data ethics specialist", "Climate risk analyst")));
        when(directions.stored(ANOTHER)).thenReturn(Optional.of(of("Somebody else's direction")));
        AssistantProperties settings = mock(AssistantProperties.class, RETURNS_DEEP_STUBS);
        when(settings.memory().enabled()).thenReturn(true);
        // a name the dataset does not know is no career: the linker names none
        EntityLinker linker = mock(EntityLinker.class);
        when(linker.link(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(Entities.NONE);
        EntityVocabulary vocabulary = mock(EntityVocabulary.class);
        when(vocabulary.current()).thenReturn(new EntityVocabulary.Snapshot(linker, Map.of("C014", "Actuary")));
        toolbox = new AssistantToolbox(null, null, null, null, vocabulary, null, null, null, null, null, null, null, null, null, null,
                Clock.systemUTC(), settings);
        toolbox.setDirections(directions);
    }

    private AssistantToolbox.Session session(long student) {
        return new AssistantToolbox.Session(student, ConversationState.empty(), 1, 1);
    }

    private String call(AssistantToolbox.Session session, String arguments) {
        return toolbox.run(new ChatModel.ToolCall("c1", AssistantToolbox.OPEN, arguments), session, TurnListener.NONE);
    }

    @Test
    void aCoachingButtonCanBeForOneOfTheStudentsOwnDirectionsAndCarriesItsTitle() {
        AssistantToolbox.Session session = session(STUDENT);
        String told = call(session, "{\"target\": \"CV_REVIEW\", \"direction\": \"data-ethics SPECIALIST\"}");

        assertThat(told).contains("Coach my CV for Data ethics specialist");
        assertThat(session.actions).singleElement().satisfies(step -> {
            assertThat(step.kind()).isEqualTo(NextStep.OPEN);
            assertThat(step.target()).isEqualTo(NextStep.CV_REVIEW);
            assertThat(step.label()).isEqualTo("Coach my CV for Data ethics specialist");
            // the title as the student was shown it, not as the model typed it; no career id travels with it
            assertThat(step.direction()).isEqualTo("Data ethics specialist");
            assertThat(step.careerId()).isNull();
        });
    }

    @Test
    void aPracticeButtonCanBeForADirectionToo() {
        AssistantToolbox.Session session = session(STUDENT);
        call(session, "{\"target\": \"INTERVIEW\", \"direction\": \"Climate risk analyst\"}");

        assertThat(session.actions).singleElement().satisfies(step -> {
            assertThat(step.target()).isEqualTo(NextStep.INTERVIEW);
            assertThat(step.label()).isEqualTo("Practise an interview for Climate risk analyst");
            assertThat(step.direction()).isEqualTo("Climate risk analyst");
        });
    }

    @Test
    void aDirectionNamedInTheCareerArgumentIsStillFoundAmongTheStudentsOwn() {
        AssistantToolbox.Session session = session(STUDENT);
        call(session, "{\"target\": \"CV_REVIEW\", \"career\": \"Climate risk analyst\"}");

        assertThat(session.actions).singleElement().satisfies(step -> assertThat(step.direction()).isEqualTo("Climate risk analyst"));
    }

    @Test
    void aTitleThatIsNotOneOfTheStudentsDirectionsMakesNoButtonAndAnotherStudentsIsNotReadable() {
        AssistantToolbox.Session session = session(STUDENT);
        String told = call(session, "{\"target\": \"CV_REVIEW\", \"direction\": \"Somebody else's direction\"}");

        assertThat(told).contains("is not one of this student's directions").contains("no button was made");
        assertThat(session.actions).isEmpty();
        // the tool reads the turn's student only: the other student's own direction works for them and for nobody else
        AssistantToolbox.Session theirs = session(ANOTHER);
        call(theirs, "{\"target\": \"INTERVIEW\", \"direction\": \"Somebody else's direction\"}");
        assertThat(theirs.actions).singleElement().satisfies(step -> assertThat(step.direction()).isEqualTo("Somebody else's direction"));
    }

    @Test
    void aModuleThatTakesNoCareerTakesNoDirectionEither() {
        AssistantToolbox.Session session = session(STUDENT);
        call(session, "{\"target\": \"PROFILE\", \"direction\": \"Data ethics specialist\"}");

        assertThat(session.actions).singleElement().satisfies(step -> {
            assertThat(step.target()).isEqualTo(NextStep.PROFILE);
            assertThat(step.direction()).isNull();
        });
    }

    @Test
    void theButtonKeepsItsDirectionInTheStoredFormAndReadsItBack() {
        NextStep step = NextStep.openDirection(NextStep.CV_REVIEW, "Coach my CV for Data ethics specialist", "Data ethics specialist");

        assertThat(step.toMap()).containsEntry("direction", "Data ethics specialist").doesNotContainKey("career_id");
        assertThat(NextStep.from(step.toMap())).isEqualTo(step);
        // a button stored before directions could be a target reads back with none
        assertThat(NextStep.from(NextStep.open(NextStep.CV_REVIEW, "Coach my CV for Actuary", "C014").toMap()).direction()).isNull();
    }
}
