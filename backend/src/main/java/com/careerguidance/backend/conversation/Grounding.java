package com.careerguidance.backend.conversation;

import java.util.List;

import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A grounding record (G-e point 7): which passages an answer was built from, by identifier, with the
 * knowledge-base version that held them. Stored as {@code messages.grounding}; empty for a "not covered"
 * reply. Identifiers, not foreign keys, so an audit can resolve them against the tagged knowledge base
 * even after a document is removed.
 *
 * <p>An answer built from the platform's own data rather than from passages records the tool that built it, like one
 * built from passages (Decision 64; G-e point 7). A record stored before tools existed has none.
 */
public record Grounding(@JsonProperty("kb_version") String kbVersion, List<Passage> passages, List<ToolUse> tools,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<WebSource> web) {

    @JsonCreator
    public Grounding {
        tools = tools == null ? List.of() : List.copyOf(tools);
        web = web == null ? List.of() : List.copyOf(web);
    }

    public Grounding(String kbVersion, List<Passage> passages) {
        this(kbVersion, passages, List.of(), List.of());
    }

    public Grounding(String kbVersion, List<Passage> passages, List<ToolUse> tools) {
        this(kbVersion, passages, tools, List.of());
    }

    /**
     * A web page an answer cites or was shown (the web tier, v2 plan 6.6; Decision 92(g)): the number its marker uses ({@code [W2]}
     * is 2), the address and title the search returned, the site's name, the date it was read, and whether it came from the trusted
     * sites or the open search. The page's text is in the message's trace, not here.
     */
    public record WebSource(int number, String url, String title, String site, @JsonProperty("read_on") String readOn,
            boolean trusted) {
    }

    /** A tool's result an answer was built from: which tool, the dataset version it read, and the careers it named. */
    public record ToolUse(String tool, @JsonProperty("dataset_version") String datasetVersion,
            @JsonProperty("career_ids") List<String> careerIds) {
    }

    /**
     * @param carried true for a passage the answer cites that was retrieved for an earlier question of the conversation
     *        (Decision 66(e)); its rank and similarity are those of the turn that retrieved it. A record stored before
     *        this existed has none, and reads as false
     */
    public record Passage(@JsonProperty("passage_id") String passageId, @JsonProperty("document_id") String documentId,
            int rank, double similarity, @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean carried) {

        public Passage(String passageId, String documentId, int rank, double similarity) {
            this(passageId, documentId, rank, similarity, false);
        }

        Passage asCarried() {
            return new Passage(passageId, documentId, rank, similarity, true);
        }
    }

    public static Grounding of(Retrieval retrieval) {
        return new Grounding(retrieval.kbVersion(), retrieval.passages().stream()
                .map(p -> new Passage(p.passageKey(), p.documentId(), p.rank(), p.similarity()))
                .toList());
    }

    /**
     * The same record with the cited passages of earlier questions added after the retrieved ones, marked as carried
     * (Decision 66(e)). A passage already listed is not listed twice.
     */
    public Grounding withCarried(List<Passage> cited) {
        List<Passage> all = new java.util.ArrayList<>(passages);
        for (Passage passage : cited) {
            if (all.stream().noneMatch(p -> p.passageId().equals(passage.passageId()))) {
                all.add(passage.asCarried());
            }
        }
        return new Grounding(kbVersion, all, tools, web);
    }

    /** The passages retrieved for the question the answer was built for, not the carried ones it also cites. */
    public List<Passage> retrieved() {
        return passages.stream().filter(p -> !p.carried()).toList();
    }

    /** Document identifiers each once: the retrieved ones in rank order, then those of cited carried passages. */
    List<String> documents() {
        return passages.stream().map(Passage::documentId).distinct().toList();
    }
}
