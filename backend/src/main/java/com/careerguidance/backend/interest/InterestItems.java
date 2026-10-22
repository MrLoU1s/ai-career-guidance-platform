package com.careerguidance.backend.interest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The instrument: the 30 items of the O*NET Mini Interest Profiler and its five answers, read at start-up from
 * {@code datasets/interest-check/mini-ip.json} (Decision 83(a)). The items are used word for word under CC BY-ND 4.0, so nothing
 * here rewords, reorders or drops one; a file that does not hold the 30 positions once each, five items of each type, and the five
 * answers scored 0 to 4 stops the backend at start-up. {@code tools/mini_ip_items.py} compares the file with the report.
 *
 * @param instrument and {@code scale}: what is stored with a result (Decision 83(c))
 * @param sourceId the source register row whose attribution the credits page shows
 * @param licenceUrl the licence the attribution names, which the screen links (CC BY-ND 4.0 asks for a link to it)
 */
public record InterestItems(String instrument, String scale, String sourceId, String licenceUrl, List<Item> items,
        List<Answer> answers) {

    public static final String FILE = "interest-check/mini-ip.json";
    public static final int ITEMS = 30;
    public static final int PER_TYPE = 5;

    /** One item: its position in O*NET's order, its Holland type (never shown to the student) and its words. */
    public record Item(int position, InterestType type, String text) {
    }

    /** One of the five answers and the score it counts for (0 to 4). */
    public record Answer(int score, String label) {
    }

    public InterestItems {
        items = List.copyOf(items);
        answers = List.copyOf(answers);
    }

    public static InterestItems load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.knowledge-base.datasets-dir (APP_DATASETS_DIR)", e);
        }
        List<Item> items = new ArrayList<>();
        for (JsonNode item : root.required("items")) {
            items.add(new Item(item.required("position").asInt(), InterestType.ofCode(item.required("type").asString().charAt(0)),
                    item.required("text").asString()));
        }
        List<Answer> answers = new ArrayList<>();
        for (JsonNode answer : root.required("answers")) {
            answers.add(new Answer(answer.required("score").asInt(), answer.required("label").asString()));
        }
        InterestItems loaded = new InterestItems(root.required("instrument").asString(), root.required("scale").asString(),
                root.required("source_id").asString(), root.required("licence_url").asString(), items, answers);
        loaded.validate(file);
        return loaded;
    }

    private void validate(Path file) {
        if (!licenceUrl.startsWith("https://")) {
            throw new IllegalStateException(file + ": licence_url must be the licence's address");
        }
        if (items.size() != ITEMS) {
            throw new IllegalStateException(file + ": the instrument has " + items.size() + " items, not " + ITEMS);
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).position() != i + 1 || items.get(i).text().isBlank()) {
                throw new IllegalStateException(file + ": the items must be listed in positions 1 to " + ITEMS + ", each with its words");
            }
        }
        for (InterestType type : InterestType.values()) {
            long count = items.stream().filter(item -> item.type() == type).count();
            if (count != PER_TYPE) {
                throw new IllegalStateException(file + ": type " + type.code() + " has " + count + " items, not " + PER_TYPE);
            }
        }
        if (answers.size() != 5) {
            throw new IllegalStateException(file + ": the answers must be the five-point format");
        }
        for (int i = 0; i < answers.size(); i++) {
            if (answers.get(i).score() != i || answers.get(i).label().isBlank()) {
                throw new IllegalStateException(file + ": the answers must be scored 0 to 4, in order, each with its words");
            }
        }
    }
}
