package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.careerguidance.backend.RealDatasets;
import com.careerguidance.backend.knowledge.Csv;

import tools.jackson.databind.json.JsonMapper;

/**
 * The task cards the second part of the interest check shows (Decision 89(a)), read from the file the backend loads at start-up. The
 * real file has one card for each unit group of an active career; the loader refuses a file with a repeated card, two cards for a
 * unit group, a card of more than 18 words, a replacement character or a source other than KeSCO-2022, so a hand-edited file stops the
 * backend. (That a card is in the KeSCO-2022 PDF word for word is proved by {@code tools/task_cards.py --gate}, which the dataset gate
 * runs, with a planted fault for each check.)
 */
class TaskCardsTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void theRealFileHasOneCardForEachUnitGroupOfAnActiveCareer() throws IOException {
        Set<String> unitGroups = Csv.read(Files.readString(RealDatasets.DIR.resolve("careers.csv"))).stream()
                .filter(row -> "active".equals(row.get("status"))).map(row -> row.get("kesco_code").substring(0, 4))
                .collect(Collectors.toSet());

        TaskCards cards = TaskCards.load(RealDatasets.DIR, json);

        assertThat(cards.unitGroups()).containsExactlyInAnyOrderElementsOf(unitGroups);
        for (String group : unitGroups) {
            TaskCards.Card card = cards.ofUnitGroup(group);
            assertThat(cards.byId(card.cardId())).isSameAs(card);
            assertThat(card.text().split("\\s+").length).isBetween(1, TaskCards.MAX_WORDS);
            assertThat(card.text()).doesNotContain("�");
        }
    }

    @Test
    void aCardOrAUnitGroupThatIsNotThereIsNull() {
        TaskCards cards = TaskCards.load(RealDatasets.DIR, json);

        assertThat(cards.byId("TC0000")).isNull();
        assertThat(cards.ofUnitGroup("0000")).isNull();
    }

    private static final String CARD = "{\"card_id\": \"TC2511\", \"unit_group\": \"2511\", \"text\": \"Planning and coordinating the work\", "
            + "\"source_page\": 141}";

    private Path file(Path dir, String source, String... cards) throws IOException {
        Files.createDirectories(dir.resolve("interest-check"));
        Path file = dir.resolve(TaskCards.FILE);
        Files.writeString(file, "{\"source_id\": \"" + source + "\", \"cards\": [" + String.join(",", cards) + "]}");
        return file;
    }

    @Test
    void aWellFormedFileLoads(@TempDir Path dir) throws IOException {
        file(dir, "KESCO2022", CARD);

        assertThat(TaskCards.load(dir, json).byId("TC2511").unitGroup()).isEqualTo("2511");
    }

    @Test
    void aFileThatBreaksARuleStopsTheBackend(@TempDir Path dir) throws IOException {
        file(dir, "KESCO2022", CARD, CARD);
        assertThatThrownBy(() -> TaskCards.load(dir, json)).isInstanceOf(IllegalStateException.class).hasMessageContaining("appears twice");

        file(dir, "KESCO2022", CARD, CARD.replace("TC2511", "TC2511b"));
        assertThatThrownBy(() -> TaskCards.load(dir, json)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("two cards");

        String nineteen = "word ".repeat(19).trim();
        file(dir, "KESCO2022", CARD.replace("Planning and coordinating the work", nineteen));
        assertThatThrownBy(() -> TaskCards.load(dir, json)).isInstanceOf(IllegalStateException.class).hasMessageContaining("18 words");

        file(dir, "KESCO2022", CARD.replace("Planning", "Plan\\uFFFDning"));
        assertThatThrownBy(() -> TaskCards.load(dir, json)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("replacement character");

        file(dir, "ONET31", CARD);
        assertThatThrownBy(() -> TaskCards.load(dir, json)).isInstanceOf(IllegalStateException.class).hasMessageContaining("KESCO2022");

        file(dir, "KESCO2022");
        assertThatThrownBy(() -> TaskCards.load(dir, json)).isInstanceOf(IllegalStateException.class).hasMessageContaining("no cards");
    }

    @Test
    void aMissingFileStopsTheBackend(@TempDir Path dir) {
        assertThatThrownBy(() -> TaskCards.load(dir, json)).hasMessageContaining("cannot read");
    }

    @Test
    void theAnonymousPilotRowCarriesTheMondayOfTheWeekAndNothingFiner() {
        // 2026-10-28 is a Wednesday; its week is the one that began on Monday 2026-10-26
        assertThat(InterestPilot.weekOf(LocalDate.of(2026, 10, 28))).isEqualTo(LocalDate.of(2026, 10, 26));
        assertThat(InterestPilot.weekOf(LocalDate.of(2026, 10, 26))).isEqualTo(LocalDate.of(2026, 10, 26));
        assertThat(InterestPilot.weekOf(LocalDate.of(2026, 11, 1))).isEqualTo(LocalDate.of(2026, 10, 26));
    }
}
