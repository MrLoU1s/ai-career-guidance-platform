package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.careerguidance.backend.RealDatasets;

import tools.jackson.databind.json.JsonMapper;

/**
 * The instrument is used word for word under CC BY-ND 4.0 (Decision 83(a)), so what the application reads is checked here for its
 * shape, and the file's words against the report by {@code tools/mini_ip_items.py} in the documentation repository. A file that
 * is not the 30 items in 30 positions, five of each type, stops the backend at start-up; these tests show it.
 */
class InterestItemsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void theRealFileHoldsTheThirtyItemsInO_NETsOrderAndTheFiveAnswers() {
        InterestItems instrument = InterestItems.load(RealDatasets.DIR, JSON);

        assertThat(instrument.instrument()).isEqualTo("mini-ip");
        assertThat(instrument.scale()).isEqualTo("5-point");
        assertThat(instrument.sourceId()).isEqualTo("ONET-MINIIP");
        assertThat(instrument.items()).hasSize(30);
        assertThat(instrument.items().stream().map(InterestItems.Item::position).toList())
                .isEqualTo(java.util.stream.IntStream.rangeClosed(1, 30).boxed().toList());
        // the first and last items, and the one the report breaks across two lines, as the report words them
        assertThat(instrument.items().getFirst().text()).isEqualTo("Build kitchen cabinets");
        assertThat(instrument.items().get(18).text()).isEqualTo("Drive a truck to deliver packages to offices and homes");
        assertThat(instrument.items().getLast().text()).isEqualTo("Stamp, sort, and distribute mail for an organization");
        // O*NET's order cycles through the types, five rounds
        assertThat(instrument.items().stream().limit(6).map(InterestItems.Item::type).toList())
                .containsExactly(InterestType.values());
        assertThat(instrument.answers().stream().map(InterestItems.Answer::label).toList())
                .containsExactly("Strongly dislike", "Dislike", "Unsure", "Like", "Strongly like");
        assertThat(instrument.answers().stream().map(InterestItems.Answer::score).toList()).containsExactly(0, 1, 2, 3, 4);
    }

    @Test
    void aFileWithTheWrongNumberOfItemsOrTheWrongTypesStopsTheBackend(@TempDir Path dir) throws IOException {
        String real = Files.readString(RealDatasets.DIR.resolve(InterestItems.FILE));

        // one item gone
        assertThatThrownBy(() -> load(dir, real.replace("    {\"position\": 30, \"type\": \"C\", \"text\": \"Stamp, sort, and distribute "
                + "mail for an organization\"}\n", "").replace("organization\"},\n  ]", "organization\"}\n  ]")))
                .isInstanceOf(RuntimeException.class);
        // one item of the wrong type: six of one, four of another
        assertThatThrownBy(() -> load(dir, real.replace("{\"position\": 12, \"type\": \"C\"", "{\"position\": 12, \"type\": \"I\"")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("has 6 items, not 5");
        // an answer scored out of order
        assertThatThrownBy(() -> load(dir, real.replace("{\"score\": 4, \"label\": \"Strongly like\"}",
                "{\"score\": 5, \"label\": \"Strongly like\"}"))).isInstanceOf(IllegalStateException.class);
        // a position repeated
        assertThatThrownBy(() -> load(dir, real.replace("\"position\": 2,", "\"position\": 1,")))
                .isInstanceOf(IllegalStateException.class);
        // and a missing file
        assertThatThrownBy(() -> InterestItems.load(dir.resolve("nowhere"), JSON)).isInstanceOf(RuntimeException.class);
    }

    private static InterestItems load(Path dir, String content) throws IOException {
        Files.createDirectories(dir.resolve("interest-check"));
        Files.writeString(dir.resolve(InterestItems.FILE), content);
        return InterestItems.load(dir, JSON);
    }

    @Test
    void nothingTheStudentSeesNamesAnItemsType() {
        // the check shows an item's words and position only; a type's words are the result's, not the question's
        List<String> texts = InterestItems.load(RealDatasets.DIR, JSON).items().stream().map(InterestItems.Item::text).toList();

        assertThat(texts).noneMatch(text -> text.toLowerCase().contains("realistic") || text.toLowerCase().contains("investigative"));
    }
}
