package com.careerguidance.backend.interest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.careerguidance.backend.picture.WorkKinds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's question bank (Decision 102, R-5; v2 plan 6.20, item 6C.1), read once from
 * {@code datasets/interest-check/question-bank.json}: the platform's own activities written for students in Kenya, each tagged with the
 * kinds of work it tests (the first the kind it mainly tests), and the opener that contrasts work with people, things, ideas and data.
 * The documentation repository's {@code tools/question_bank.py --check} (step 14 of its gate) is what makes the file fit to read; this
 * refuses one whose tags name a kind that is not in {@link WorkKinds}, so a bank out of step with the career pictures stops the backend at
 * start-up. It is not a published instrument, and nothing it says claims to be.
 */
public record QuestionBank(String version, List<Choice> answers, Opener opener, List<Activity> activities) {

    public static final String FILE = "interest-check/question-bank.json";

    /** The weight of a question's first kind and of each other kind it names. */
    public static final double MAIN = 1.0;
    public static final double ALSO = 0.5;

    /** An answer, or one of the opener's choices: its words and, for a choice, the kinds of work it is about. */
    public record Choice(String id, String text, List<String> kinds) {
    }

    /** The first question every check asks: four choices, one for each of people, things, ideas and data. */
    public record Opener(String id, String text, List<Choice> choices) {
    }

    /** One activity: an identifier, its words, and the kinds of work it tests, the main one first. */
    public record Activity(String id, String text, List<String> kinds) {
    }

    public QuestionBank {
        answers = List.copyOf(answers);
        activities = List.copyOf(activities);
    }

    public static QuestionBank load(Path datasetsDir, JsonMapper json, WorkKinds kinds) {
        Path file = datasetsDir.resolve(FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        List<Choice> answers = new ArrayList<>();
        for (JsonNode answer : root.required("answers")) {
            answers.add(new Choice(answer.required("id").asString(), answer.required("label").asString(), List.of()));
        }
        if (!answers.stream().map(Choice::id).toList().equals(List.of("enjoy", "unsure", "avoid"))) {
            throw new IllegalStateException(file + ": the answers must be enjoy, unsure and avoid");
        }
        JsonNode op = root.required("opener");
        List<Choice> choices = new ArrayList<>();
        for (JsonNode choice : op.required("choices")) {
            choices.add(new Choice(choice.required("group").asString(), choice.required("text").asString(),
                    tags(choice.required("kinds"), kinds, file)));
        }
        if (choices.size() != 4) {
            throw new IllegalStateException(file + ": the opener has four choices");
        }
        List<Activity> activities = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode activity : root.required("activities")) {
            String id = activity.required("id").asString();
            if (!ids.add(id) || id.equals(op.required("id").asString())) {
                throw new IllegalStateException(file + ": the question " + id + " is listed twice");
            }
            activities.add(new Activity(id, activity.required("text").asString(), tags(activity.required("kinds"), kinds, file)));
        }
        if (activities.isEmpty()) {
            throw new IllegalStateException(file + ": the bank has no activity");
        }
        return new QuestionBank(root.required("version").asString(), answers,
                new Opener(op.required("id").asString(), op.required("text").asString(), List.copyOf(choices)), activities);
    }

    private static List<String> tags(JsonNode named, WorkKinds kinds, Path file) {
        List<String> out = new ArrayList<>();
        named.forEach(kind -> out.add(kind.asString()));
        if (out.isEmpty() || out.size() > 3 || out.stream().distinct().count() != out.size()
                || out.stream().anyMatch(kind -> kinds.indexOf(kind) < 0)) {
            throw new IllegalStateException(file + ": every question names one to three kinds of work from " + WorkKinds.FILE
                    + ", each once (" + out + ")");
        }
        return List.copyOf(out);
    }

    public Optional<Activity> activity(String id) {
        return activities.stream().filter(a -> a.id().equals(id)).findFirst();
    }

    /** The activities by identifier, in the bank's order. */
    public Map<String, Activity> byId() {
        Map<String, Activity> map = new LinkedHashMap<>();
        activities.forEach(a -> map.put(a.id(), a));
        return map;
    }

    /** The weight of the kind at {@code position} in a question's list of kinds. */
    public static double weight(int position) {
        return position == 0 ? MAIN : ALSO;
    }
}
