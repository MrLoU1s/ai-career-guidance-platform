package com.careerguidance.backend.interest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.careerguidance.backend.picture.FieldStrands;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's second layer's question bank (Decision 146), read once from {@code datasets/interest-check/strand-bank.json}:
 * for each field of {@link FieldStrands}, questions about real work drawn from the KeSCO unit groups' task lists, each tagged with
 * one to three strands (the first the one it mainly tests). Written once offline and gated by the documentation repository's
 * {@code tools/field_strands.py --check}; this refuses one whose tags name a strand that is not listed, so a bank out of step with the
 * strands stops the backend at start-up. Answered like an activity: "I'd enjoy it", "Not sure" or "I'd rather not". Not a published
 * instrument, and nothing it says claims to be.
 */
public record StrandBank(String version, List<Question> questions) {

    public static final String FILE = "interest-check/strand-bank.json";

    /** One question: its identifier ({@code S-field-NN}), its field, its words, and the strands it tests, the main one first. */
    public record Question(String id, String fieldId, String text, List<String> strands) {
    }

    public StrandBank {
        questions = List.copyOf(questions);
    }

    public static StrandBank load(Path datasetsDir, JsonMapper json, FieldStrands strands) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        List<Question> questions = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode q : root.required("questions")) {
            String id = q.required("id").asString();
            if (!id.matches("S-[a-z]+-\\d{2}") || !ids.add(id)) {
                throw new IllegalStateException(file + ": the question " + id + " must be S-field-NN and listed once");
            }
            String fieldId = id.split("-")[1];
            List<String> tags = new ArrayList<>();
            q.required("strands").forEach(t -> tags.add(t.asString()));
            if (tags.isEmpty() || tags.size() > 3 || tags.stream().distinct().count() != tags.size()
                    || tags.stream().anyMatch(t -> strands.fieldOfStrand(t).map(f -> !f.id().equals(fieldId)).orElse(true))) {
                throw new IllegalStateException(file + ": the question " + id + " names one to three strands of its field, each once ("
                        + tags + ")");
            }
            questions.add(new Question(id, fieldId, q.required("text").asString(), List.copyOf(tags)));
        }
        if (questions.isEmpty()) {
            throw new IllegalStateException(file + ": the bank has no question");
        }
        return new StrandBank(root.required("version").asString(), questions);
    }

    public Optional<Question> question(String id) {
        return questions.stream().filter(q -> q.id().equals(id)).findFirst();
    }

    /** Whether an identifier the client sent names a strand question (and not a kinds activity or a scenario). */
    public static boolean isStrandId(String id) {
        return id != null && id.startsWith("S-");
    }
}
