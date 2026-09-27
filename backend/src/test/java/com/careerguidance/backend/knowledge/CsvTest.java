package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CsvTest {

    @Test
    void quotedFieldsKeepCommasQuotesAndNewlines() {
        List<Map<String, String>> rows = Csv.read("id,title\n"
                + "a,\"Interview practice, part 1\"\n"
                + "b,\"The \"\"STAR\"\" method\"\n"
                + "c,\"two\nlines\"\n");

        assertThat(rows).extracting(row -> row.get("title"))
                .containsExactly("Interview practice, part 1", "The \"STAR\" method", "two\nlines");
    }

    @Test
    void crlfEndingsAndABlankLastLineAreAccepted() {
        assertThat(Csv.read("id,title\r\na,b\r\n\r\n")).containsExactly(Map.of("id", "a", "title", "b"));
    }

    @Test
    void aRowWithTheWrongNumberOfFieldsIsRefused() {
        assertThatThrownBy(() -> Csv.read("id,title\na,b,c\n")).isInstanceOf(IllegalArgumentException.class);
    }
}
