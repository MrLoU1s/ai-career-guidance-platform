package com.careerguidance.backend.interest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The task cards of the interest check's second part (Decision 89(a)): one card for each KeSCO-2022 unit group of an active career,
 * read at start-up from {@code datasets/interest-check/task-cards.json}. A card's text is a run of one task from the unit group's
 * own list in KeSCO-2022, at most 18 words, which {@code tools/task_cards.py --gate} proves against the PDF; no model writes or
 * rewords one, and nothing here does either. The loader repeats the cheap checks, so a file that was edited by hand stops the
 * backend at start-up and not at a student's first card.
 */
public final class TaskCards {

    public static final String FILE = "interest-check/task-cards.json";
    public static final int MAX_WORDS = 18;

    /** @param unitGroup the first four digits of the KeSCO code; @param sourcePage the PDF page the card begins on */
    public record Card(String cardId, String unitGroup, String text, int sourcePage) {
    }

    private final Map<String, Card> byId;
    private final Map<String, Card> byUnitGroup;

    public TaskCards(List<Card> cards) {
        Map<String, Card> ids = new LinkedHashMap<>();
        Map<String, Card> groups = new LinkedHashMap<>();
        for (Card card : cards) {
            if (card.cardId() == null || card.cardId().isBlank() || card.cardId().length() > 20) {
                throw new IllegalStateException(FILE + ": a card has no usable identifier");
            }
            if (card.unitGroup() == null || !card.unitGroup().matches("\\d{4}")) {
                throw new IllegalStateException(FILE + ": " + card.cardId() + " has no four-digit unit group");
            }
            String text = card.text() == null ? "" : card.text();
            if (text.isBlank() || text.split("\\s+").length > MAX_WORDS || text.indexOf('�') >= 0) {
                throw new IllegalStateException(FILE + ": " + card.cardId() + " has no text, more than " + MAX_WORDS
                        + " words or a replacement character");
            }
            if (ids.put(card.cardId(), card) != null) {
                throw new IllegalStateException(FILE + ": " + card.cardId() + " appears twice");
            }
            if (groups.put(card.unitGroup(), card) != null) {
                throw new IllegalStateException(FILE + ": unit group " + card.unitGroup() + " has two cards");
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalStateException(FILE + ": there are no cards");
        }
        this.byId = Map.copyOf(ids);
        this.byUnitGroup = Map.copyOf(groups);
    }

    public static TaskCards load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.knowledge-base.datasets-dir (APP_DATASETS_DIR)", e);
        }
        if (!"KESCO2022".equals(root.required("source_id").asString())) {
            throw new IllegalStateException(file + ": the cards' source must be KESCO2022");
        }
        List<Card> cards = new ArrayList<>();
        for (JsonNode card : root.required("cards")) {
            cards.add(new Card(card.required("card_id").asString(), card.required("unit_group").asString(),
                    card.required("text").asString(), card.required("source_page").asInt()));
        }
        return new TaskCards(cards);
    }

    /** The card with this identifier, or null. */
    public Card byId(String cardId) {
        return byId.get(cardId);
    }

    /** The one card of this unit group, or null when the unit group has none (it is then never asked). */
    public Card ofUnitGroup(String unitGroup) {
        return byUnitGroup.get(unitGroup);
    }

    public java.util.Set<String> unitGroups() {
        return byUnitGroup.keySet();
    }
}
