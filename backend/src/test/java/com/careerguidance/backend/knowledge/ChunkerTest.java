package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.Chunker.Passage;

/**
 * The port must behave as {@code tools/chunk_kb.py} does. The full-corpus comparison against the Python
 * tool's own output is the Stage 1 checkpoint; these pin the rules one at a time.
 */
class ChunkerTest {

    private static String words(int from, int to) {
        return IntStream.range(from, to).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));
    }

    private static String document(String... sections) {
        return "# Title\n\n> Scope: a scope line\n\n" + String.join("\n\n", sections) + "\n\n*Attribution line.*\n";
    }

    @Test
    void aShortSectionIsOnePassageKeyedByDocumentSlugAndIndex() {
        List<Passage> passages = Chunker.chunkDocument("cv-content", document("## What a CV is\n\nOne two three."), 250, 50);

        assertThat(passages).containsExactly(new Passage("cv-content#what-a-cv-is#0", "cv-content", "What a CV is", 0, 3,
                "One two three."));
    }

    @Test
    void aLongSectionSlidesByChunkSizeMinusOverlapAndStopsAtItsEnd() {
        List<Passage> passages = Chunker.chunkDocument("d", document("## S\n\n" + words(0, 600)), 250, 50);

        assertThat(passages).extracting(Passage::chunkIndex).containsExactly(0, 1, 2);
        assertThat(passages.get(0).text()).isEqualTo(words(0, 250));
        assertThat(passages.get(1).text()).isEqualTo(words(200, 450));
        assertThat(passages.get(2).text()).isEqualTo(words(400, 600));
    }

    @Test
    void theBoundaryIsExactAtTheChunkSize() {
        assertThat(Chunker.chunkDocument("d", document("## S\n\n" + words(0, 250)), 250, 50)).hasSize(1);

        List<Passage> justOver = Chunker.chunkDocument("d", document("## S\n\n" + words(0, 251)), 250, 50);
        assertThat(justOver).extracting(Passage::wordCount).containsExactly(250, 51);
        assertThat(justOver.get(1).text()).isEqualTo(words(200, 251));
    }

    @Test
    void aPassageNeverSpansASectionBoundary() {
        List<Passage> passages = Chunker.chunkDocument("d", document("## First\n\na b", "## Second\n\nc d"), 250, 50);

        assertThat(passages).extracting(Passage::section, Passage::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("First", "a b"),
                        org.assertj.core.groups.Tuple.tuple("Second", "c d"));
    }

    @Test
    void theTitleTheScopeLineAndEveryCopyOfTheAttributionLineAreLeftOut() {
        String text = "# Title\n> Scope: kept out\n## S\n\nbody\n*Attribution line.*\nmore\n\n*Attribution line.*\n";

        assertThat(Chunker.chunkDocument("d", text, 250, 50)).extracting(Passage::text).containsExactly("body more");
    }

    @Test
    void textBeforeTheFirstSectionIsNotChunked() {
        assertThat(Chunker.chunkDocument("d", "# Title\n\nintro words\n\n## S\n\nbody\n\nlast\n", 250, 50))
                .extracting(Passage::text).containsExactly("body");
    }

    @Test
    void wordsSplitOnPythonWhitespaceIncludingNoBreakSpaces() {
        assertThat(Chunker.pythonSplit("a b c d \t\ne")).containsExactly("a", "b", "c", "d", "e");
        // Not whitespace to Python, so not a separator here either.
        assertThat(Chunker.pythonSplit("a​b")).containsExactly("a​b");
    }

    @Test
    void headingsAreStrippedAndSlugifiedAsThePythonToolDoes() {
        assertThat(Chunker.chunkDocument("d", document("##   Spaced out  \n\nx"), 250, 50).get(0).section())
                .isEqualTo("Spaced out");
        assertThat(Chunker.slugify("C++ & Co. (2025)")).isEqualTo("c-co-2025");
        assertThat(Chunker.slugify("!!!")).isEqualTo("section");
    }

    @Test
    void anOverlapNotSmallerThanTheChunkSizeIsRefused() {
        assertThatThrownBy(() -> Chunker.chunkDocument("d", document("## S\n\n" + words(0, 20)), 10, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
