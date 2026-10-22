package com.careerguidance.backend.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The fixed reply when no passage clears the threshold (FR-03; G-e point 2): the knowledge base does not
 * cover the question, and these are the topics it does cover (C6 point 11).
 *
 * <p>The topics are built from the document register, not typed as a list, so the reply cannot claim a part
 * that is not there or leave out one that is. Only the readable labels live here. A category in the rule
 * file or the register with no label stops the backend at startup instead of producing a stale reply.
 */
public final class NotCoveredReply {

    static final Map<String, String> LABELS = Map.of(
            "cv-preparation", "preparing a CV",
            "interview-practice", "interview practice",
            "sector-overview", "overviews of economic sectors and occupational fields",
            "career-planning", "career planning",
            "career-profile", "profiles of %d careers",
            "platform-guide", "how this platform works");

    private final String topics;

    /** A category as a short phrase for a sentence about the nearest topic (no count): "career profiles". */
    public static String nearLabel(String category) {
        String label = LABELS.get(category);
        return label == null ? null : label.replace("profiles of %d careers", "career profiles");
    }

    private NotCoveredReply(String topics) {
        this.topics = topics;
    }

    public String text() {
        return "The knowledge base doesn't cover that question yet. It covers: " + topics + ".";
    }

    /** The covered topics as one phrase, so the model's scope decline names exactly what this reply names. */
    public String coveredTopics() {
        return topics;
    }

    public static NotCoveredReply load(Path datasetsDir, JsonMapper json) {
        JsonNode categories;
        String register;
        try {
            categories = json.readTree(Files.readString(datasetsDir.resolve(RetrievalRules.RULES_FILE)))
                    .required("knowledge_base").required("categories");
            register = Files.readString(datasetsDir.resolve("knowledge-base/documents.csv"));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the knowledge-base register or rules under " + datasetsDir, e);
        }
        List<String> order = new ArrayList<>();
        categories.forEach(category -> order.add(category.asString()));
        return build(order, Csv.read(register).stream().map(row -> row.get("category")).toList());
    }

    /** {@code order} is the rule file's category order; {@code registered} is each document's category. */
    static NotCoveredReply build(List<String> order, List<String> registered) {
        Set<String> all = new LinkedHashSet<>(order);
        all.addAll(registered);
        for (String category : all) {
            if (!LABELS.containsKey(category)) {
                throw new IllegalStateException("knowledge-base category '" + category + "' has no label in "
                        + NotCoveredReply.class.getSimpleName() + ", so the not-covered reply would not name it");
            }
        }
        List<String> topics = new ArrayList<>();
        for (String category : order) {
            long documents = registered.stream().filter(category::equals).count();
            if (documents > 0) {
                topics.add(String.format(LABELS.get(category), documents));
            }
        }
        if (topics.isEmpty()) {
            throw new IllegalStateException("the knowledge-base register lists no documents");
        }
        String list = topics.size() == 1 ? topics.get(0)
                : String.join(", ", topics.subList(0, topics.size() - 1)) + ", and " + topics.get(topics.size() - 1);
        return new NotCoveredReply(list);
    }
}
