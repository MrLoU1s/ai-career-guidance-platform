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
 * The KeSCO-2022 unit group of every active career, with its heading, definition and task list as KeSCO-2022 prints them (Decision
 * 95(a)), read at start-up from {@code datasets/interest-check/unit-group-tasks.json}. The language model reads them when it writes
 * the interest check's questions, so that each question is about the real work of the careers it is meant to separate. The
 * documentation repository's {@code tools/unit_group_tasks.py --gate} proves every text against the PDF; nothing here rewords one.
 * The loader repeats the cheap checks, so a file edited by hand stops the backend at start-up.
 */
public final class UnitGroupTasks {

    public static final String FILE = "interest-check/unit-group-tasks.json";

    /** @param unitGroup the first four digits of the KeSCO code; @param page the PDF page the unit group begins on */
    public record UnitGroup(String unitGroup, String heading, String definition, List<String> tasks, int page) {

        public UnitGroup {
            tasks = List.copyOf(tasks);
        }
    }

    private final Map<String, UnitGroup> byCode;
    private final String version;

    public UnitGroupTasks(List<UnitGroup> groups, String version) {
        Map<String, UnitGroup> codes = new LinkedHashMap<>();
        for (UnitGroup group : groups) {
            if (group.unitGroup() == null || !group.unitGroup().matches("\\d{4}")) {
                throw new IllegalStateException(FILE + ": a unit group has no four-digit code");
            }
            if (group.heading() == null || group.heading().isBlank() || group.tasks().isEmpty()
                    || group.tasks().stream().anyMatch(task -> task == null || task.isBlank() || task.indexOf('�') >= 0)) {
                throw new IllegalStateException(FILE + ": unit group " + group.unitGroup() + " has no heading, no tasks, an empty task "
                        + "or a replacement character");
            }
            if (codes.put(group.unitGroup(), group) != null) {
                throw new IllegalStateException(FILE + ": unit group " + group.unitGroup() + " appears twice");
            }
        }
        if (codes.isEmpty()) {
            throw new IllegalStateException(FILE + ": there are no unit groups");
        }
        this.byCode = Map.copyOf(codes);
        this.version = version;
    }

    public static UnitGroupTasks load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.knowledge-base.datasets-dir (APP_DATASETS_DIR)", e);
        }
        if (!"KESCO2022".equals(root.required("source_id").asString())) {
            throw new IllegalStateException(file + ": the source must be KESCO2022");
        }
        List<UnitGroup> groups = new ArrayList<>();
        for (JsonNode group : root.required("unit_groups")) {
            List<String> tasks = new ArrayList<>();
            group.required("tasks").forEach(task -> tasks.add(task.asString()));
            groups.add(new UnitGroup(group.required("unit_group").asString(), group.required("heading").asString(),
                    group.path("definition").asString(""), tasks, group.required("page").asInt()));
        }
        return new UnitGroupTasks(groups, root.path("version").asString(""));
    }

    /** The unit group with this code, or null when the file has none (a career of it is then described without tasks). */
    public UnitGroup of(String unitGroup) {
        return byCode.get(unitGroup);
    }

    public String version() {
        return version;
    }
}
