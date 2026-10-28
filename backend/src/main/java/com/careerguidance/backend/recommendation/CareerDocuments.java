package com.careerguidance.backend.recommendation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.careerguidance.backend.interest.UnitGroupTasks;
import com.careerguidance.backend.knowledge.Csv;

/**
 * A career's text for the fused ranking (Decision 94 option 1; v2 plan 6.12): what the record says, what its KeSCO-2022 unit group's
 * workers do, where O*NET says the work is done, and the first clause of its entry route, each part labelled, in the rule file's order.
 * The sealed method's text (the four fields joined by a space) never passes through here.
 *
 * <p>Every part is the curated data's own words: the record's fields as the careers dataset holds them, the tasks as KeSCO-2022 prints
 * them ({@code interest-check/unit-group-tasks.json}, gated by the documentation repository's {@code tools/unit_group_tasks.py}), the
 * settings as O*NET names them ({@code occupation-extras.csv}, written and checked by {@code tools/occupation_extras.py}). Nothing is
 * reworded. A career whose unit group or occupation has no entry is described without that part.
 */
public final class CareerDocuments {

    static final String EXTRAS_FILE = "occupation-extras.csv";

    /** The fields of a career record the text reads. */
    public record Record(String careerId, String kescoCode, String title, String description, String requiredSkills,
            String relatedFields, String entryRoutes) {
    }

    /** The columns of occupation-extras.csv the text may read: the work settings (Decision 94) and D2's three (Decision 98). */
    static final List<String> EXTRA_COLUMNS = List.of("settings", "knowledge", "tools", "activities");

    private final List<String> fields;
    private final UnitGroupTasks unitGroups;
    private final Map<String, Map<String, String>> extras;
    private final Pattern sentenceSplit;

    /** With work settings only, as the tests of Decision 96 build it. */
    CareerDocuments(List<String> fields, UnitGroupTasks unitGroups, Map<String, String> settings, Pattern sentenceSplit) {
        this(fields, unitGroups, Map.of("settings", settings), sentenceSplit, true);
    }

    /** {@code extras}: column -> career -> value. */
    CareerDocuments(List<String> fields, UnitGroupTasks unitGroups, Map<String, Map<String, String>> extras, Pattern sentenceSplit,
            boolean byColumn) {
        this.fields = List.copyOf(fields);
        this.unitGroups = unitGroups;
        Map<String, Map<String, String>> copy = new HashMap<>();
        extras.forEach((column, values) -> copy.put(column, Map.copyOf(values)));
        this.extras = Map.copyOf(copy);
        this.sentenceSplit = sentenceSplit;
    }

    public static CareerDocuments load(Path datasetsDir, RankingV2Rules rules, UnitGroupTasks unitGroups, Pattern sentenceSplit) {
        Path file = datasetsDir.resolve(EXTRAS_FILE);
        Map<String, Map<String, String>> extras = new HashMap<>();
        try {
            for (Map<String, String> row : Csv.read(Files.readString(file))) {
                for (String column : EXTRA_COLUMNS) {
                    String value = row.get(column);
                    if (value == null) {
                        throw new IllegalStateException(file + " has no " + column
                                + " column: run tools/occupation_extras.py (Decisions 94 and 98)");
                    }
                    if (!value.isBlank()) {
                        extras.computeIfAbsent(column, c -> new HashMap<>()).put(row.get("career_id"), value.strip());
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        return new CareerDocuments(rules.documentFields(), unitGroups, extras, sentenceSplit, true);
    }

    /** The career's text, without the task label (the recommender puts it before every career's text). */
    public String of(Record career) {
        List<String> parts = new ArrayList<>();
        for (String field : fields) {
            String part = switch (field) {
                case "title" -> sentence(career.title());
                case "description" -> sentence(career.description());
                case "tasks" -> labelled("Tasks", tasks(career));
                case "required_skills" -> labelled("Skills", career.requiredSkills());
                case "related_fields" -> labelled("Fields of study", career.relatedFields());
                case "settings" -> labelled("Work settings", extra("settings", career));
                case "knowledge" -> labelled("Knowledge areas", extra("knowledge", career));
                case "activities" -> labelled("Work activities", extra("activities", career));
                case "tools" -> labelled("Tools and technology", extra("tools", career));
                case "route" -> labelled("Entry route", route(career.entryRoutes()));
                default -> null;
            };
            if (part != null) {
                parts.add(part);
            }
        }
        return String.join(" ", parts);
    }

    private String extra(String column, Record career) {
        return extras.getOrDefault(column, Map.of()).get(career.careerId());
    }

    private String tasks(Record career) {
        String code = career.kescoCode();
        UnitGroupTasks.UnitGroup group = code == null || code.length() < 4 ? null : unitGroups.of(code.substring(0, 4));
        return group == null ? null : String.join("; ", group.tasks());
    }

    /** The entry route's first clause: up to the first semicolon or the end of its first sentence, whichever comes first. */
    String route(String entryRoutes) {
        if (entryRoutes == null || entryRoutes.isBlank()) {
            return null;
        }
        String first = sentenceSplit.split(entryRoutes.strip(), 2)[0];
        int semicolon = first.indexOf(';');
        return (semicolon >= 0 ? first.substring(0, semicolon) : first).strip();
    }

    private static String labelled(String label, String value) {
        return value == null || value.isBlank() ? null : sentence(label + ": " + value.strip());
    }

    private static String sentence(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.strip();
        return t.endsWith(".") ? t : t + ".";
    }
}
