package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.memory.DirectionTitle;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.memory.MemoryStore.CareerMark;
import com.careerguidance.backend.recommendation.CareerDirections.Direction;

/**
 * Decision 150: a mark on a direction beyond the catalogue is kept by its title, read back as a title, and read by the next list as a mark
 * on a career is. "Not for me" is passed to the directions as avoided: it is told to the model, and a direction that is the title (or the
 * title of one the student already acted on) is dropped from the reply and from every list, so it is never suggested again.
 */
class CareerDirectionsMarksTest {

    private static final String REPLY = """
            {"directions": [
              {"title": "Data ethics specialist", "why": "It joins what you build with what you care about.", "how_people_enter": "Often from law or data science.", "nearest_in_catalogue": ["Actuary"]},
              {"title": "Climate risk analyst", "why": "You like data and the outdoors.", "how_people_enter": "Often from statistics.", "nearest_in_catalogue": []},
              {"title": "Policy analyst", "why": "You write clearly and care about fairness.", "how_people_enter": "Often from social science.", "nearest_in_catalogue": []},
              {"title": "Sustainability reporting lead", "why": "You like structure and the outdoors.", "how_people_enter": "Often from accounting.", "nearest_in_catalogue": []}]}""";

    private static final Map<String, String> CATALOGUE = Map.of("C014", "Actuary");

    @Test
    void aTitleMarkedNotForMeOrAlreadyActedOnIsDroppedFromTheModelsReply() {
        CareerDirections.Checked all = CareerDirections.check(REPLY, CATALOGUE);
        assertThat(all.directions()).extracting(Direction::title)
                .containsExactly("Data ethics specialist", "Climate risk analyst", "Policy analyst", "Sustainability reporting lead");

        // the keys are the titles folded: a rewording that differs only in case, accents or punctuation is the same direction
        CareerDirections.Checked excluded = CareerDirections.check(REPLY, CATALOGUE, Set.of(DirectionActs.key("DATA-ethics  specialist")));
        assertThat(excluded.refusal()).isNull();
        assertThat(excluded.directions()).extracting(Direction::title)
                .containsExactly("Climate risk analyst", "Policy analyst", "Sustainability reporting lead");
    }

    @Test
    void whenTooFewAreLeftTheReplyIsRefusedSoTheModelIsAskedAgain() {
        CareerDirections.Checked checked = CareerDirections.check(REPLY, CATALOGUE,
                Set.of(DirectionActs.key("Data ethics specialist"), DirectionActs.key("Climate risk analyst")));
        // two remain of the four: fewer than three, so it is refused with the reason and written again, never padded
        assertThat(checked.directions()).isEmpty();
        assertThat(checked.refusal()).contains("fewer than 3");
    }

    @Test
    void theListLeavesOutADirectionMarkedNotForMeAndCarriesInterested() {
        List<Direction> kept = List.of(new Direction("Data ethics specialist", "Why.", "How.", List.of()),
                new Direction("Climate risk analyst", "Why.", "How.", List.of()), new Direction("Policy analyst", "Why.", "How.", List.of()));
        Map<String, CareerMark> marks = new LinkedHashMap<>();
        marks.put(DirectionActs.key("climate RISK analyst"), CareerMark.NOT_FOR_ME);
        marks.put(DirectionActs.key("Policy analyst"), CareerMark.INTERESTED);

        List<Direction> shown = CareerDirections.withMarks(kept, marks);

        assertThat(shown).extracting(Direction::title).containsExactly("Data ethics specialist", "Policy analyst");
        assertThat(shown).extracting(Direction::mark).containsExactly(null, "interested");
    }

    @Test
    void aMarkOnADirectionIsStoredUnderAShortTopicNoCareerIdCanHaveAndReadBackAsATitle() {
        String title = "Sustainability and climate-risk reporting lead";
        String topic = CareerMark.NOT_FOR_ME.ofDirection(title);

        // a topic holds forty characters; a title sixty
        assertThat(topic).hasSizeLessThanOrEqualTo(40).startsWith("notfor:d-");
        assertThat(CareerMark.onDirection(topic)).isTrue();
        assertThat(CareerMark.onDirection(CareerMark.NOT_FOR_ME.of("C014"))).isFalse();
        assertThat(CareerMark.from(topic)).contains(CareerMark.NOT_FOR_ME);
        // two writings of one title are one topic; another title is another
        assertThat(CareerMark.NOT_FOR_ME.ofDirection("SUSTAINABILITY and climate risk reporting  lead")).isEqualTo(topic);
        assertThat(CareerMark.NOT_FOR_ME.ofDirection("Data ethics specialist")).isNotEqualTo(topic);
        assertThat(CareerMark.INTERESTED.ofDirection(title)).startsWith("interested:d-");
        assertThat(DirectionTitle.digest(title)).matches("[0-9a-f]{10}");
    }

    @Test
    void theMarksAreReadBackFromTheStudentsKeptDecisionsAsTitlesAndNothingElseIsTaken() {
        MemoryStore memory = mock(MemoryStore.class);
        Instant at = Instant.parse("2026-11-15T10:00:00Z");
        when(memory.directionMarks(7L)).thenCallRealMethod();
        when(memory.usable(7L)).thenReturn(List.of(
                new Memory(1, Memory.Kind.DECISION, "Not for me: Data ethics specialist", Memory.Source.EVENT, "recommendations",
                        CareerMark.NOT_FOR_ME.ofDirection("Data ethics specialist"), Memory.Status.KEPT, null, null, at, at),
                new Memory(2, Memory.Kind.DECISION, "Interested in Policy analyst", Memory.Source.EVENT, "recommendations",
                        CareerMark.INTERESTED.ofDirection("Policy analyst"), Memory.Status.KEPT, null, null, at, at),
                // a mark on a catalogue career and a note of the student's own are not direction marks
                new Memory(3, Memory.Kind.DECISION, "Not for me: Actuary", Memory.Source.EVENT, "recommendations",
                        CareerMark.NOT_FOR_ME.of("C014"), Memory.Status.KEPT, null, null, at, at),
                new Memory(4, Memory.Kind.NOTE, "I like data", Memory.Source.STATED, null, null, Memory.Status.KEPT, null, null, at, at)));

        assertThat(memory.directionMarks(7L)).containsExactly(
                new MemoryStore.DirectionMark("Data ethics specialist", CareerMark.NOT_FOR_ME),
                new MemoryStore.DirectionMark("Policy analyst", CareerMark.INTERESTED));
    }

    @Test
    void theKeyFoldsCaseAccentsAndPunctuationAndMatchesTheDirectionProfilesOwn() {
        assertThat(DirectionActs.key("  Data-ethics  Specialist ")).isEqualTo("data ethics specialist");
        assertThat(DirectionActs.key("Ingénieur données")).isEqualTo("ingenieur donnees");
        assertThat(DirectionActs.key(null)).isEmpty();
        assertThat(DirectionActs.key("!!!")).isEmpty();
    }
}
