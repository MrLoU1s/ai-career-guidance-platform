package com.careerguidance.backend.cvcoaching;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.careerguidance.backend.knowledge.Csv;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CV coaching's one vocabulary (Decision 97, C3; Decision 98): every career's tools and knowledge areas from
 * {@code occupation-extras.csv}, and the groups of {@code coaching/vocabulary.json} that say which ways of writing a term mean the
 * same thing. A CV line that names a requirement's term, in any of its forms, shows that requirement at least partly, so the same
 * thing in other words is never marked missing; and a rewrite that names a term its line does not is adding a fact.
 *
 * <p>Terms are compared in lower case, by whole words. A one-character form (C, R) is never matched alone.
 */
public final class CoachingVocabulary {

    static final String FILE = "coaching/vocabulary.json";
    static final String EXTRAS_FILE = "occupation-extras.csv";

    /** form (lower case) -> its group's forms, the shown one first. */
    private final Map<String, List<String>> groups;
    /** every form, longest first, each with its compiled whole-word pattern */
    private final List<Map.Entry<String, Pattern>> forms;

    CoachingVocabulary(List<List<String>> aliasGroups, Set<String> terms) {
        Map<String, List<String>> byForm = new HashMap<>();
        for (List<String> group : aliasGroups) {
            List<String> lower = group.stream().map(f -> f.strip().toLowerCase(Locale.ROOT)).filter(f -> !f.isEmpty()).toList();
            for (String form : lower) {
                byForm.put(form, lower);
            }
        }
        for (String term : terms) {
            String t = term.strip().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) {
                byForm.putIfAbsent(t, List.of(t));
            }
        }
        this.groups = Map.copyOf(byForm);
        List<Map.Entry<String, Pattern>> compiled = new ArrayList<>();
        byForm.keySet().stream().filter(f -> f.length() > 1).sorted((a, b) -> b.length() - a.length() != 0 ? b.length() - a.length()
                : a.compareTo(b)).forEach(f -> compiled.add(Map.entry(f, Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(f)
                        + "(?![\\p{L}\\p{N}+#])"))));
        this.forms = List.copyOf(compiled);
    }

    public static CoachingVocabulary load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(FILE);
        List<List<String>> aliasGroups = new ArrayList<>();
        Set<String> terms = new LinkedHashSet<>();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            for (JsonNode group : root.required("groups")) {
                List<String> forms = new ArrayList<>();
                group.forEach(f -> forms.add(f.asString()));
                if (forms.size() < 2) {
                    throw new IllegalStateException(file + ": every group names at least two forms");
                }
                aliasGroups.add(forms);
            }
            Path extras = datasetsDir.resolve(EXTRAS_FILE);
            for (Map<String, String> row : Csv.read(Files.readString(extras))) {
                for (String column : List.of("tools", "knowledge")) {
                    for (String term : row.getOrDefault(column, "").split(";")) {
                        terms.add(term.strip());
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        return new CoachingVocabulary(aliasGroups, terms);
    }

    /** The terms the text names, each as its group's shown form in lower case; a longer form is preferred to one inside it. */
    public Set<String> termsIn(String text) {
        String t = text == null ? "" : CoachingChecks.comparable(text);
        Set<String> found = new LinkedHashSet<>();
        List<int[]> taken = new ArrayList<>();
        for (Map.Entry<String, Pattern> form : forms) {
            var m = form.getValue().matcher(t);
            while (m.find()) {
                int start = m.start();
                int end = m.end();
                if (taken.stream().noneMatch(r -> start < r[1] && end > r[0])) {
                    taken.add(new int[] {start, end});
                    found.add(groups.get(form.getKey()).get(0));
                }
            }
        }
        return found;
    }

    /** Every form of the term's group, in lower case; the term alone when it is in no group. */
    public List<String> aliasesOf(String term) {
        String t = term == null ? "" : term.strip().toLowerCase(Locale.ROOT);
        return groups.getOrDefault(t, List.of(t));
    }

    /** Whether the text names the term in any of its forms. */
    public boolean names(String text, String term) {
        Set<String> wanted = new LinkedHashSet<>(aliasesOf(term));
        wanted.add(term.strip().toLowerCase(Locale.ROOT));
        Set<String> canonical = new LinkedHashSet<>();
        for (String w : wanted) {
            canonical.add(groups.getOrDefault(w, List.of(w)).get(0));
        }
        return termsIn(text).stream().anyMatch(canonical::contains);
    }
}
