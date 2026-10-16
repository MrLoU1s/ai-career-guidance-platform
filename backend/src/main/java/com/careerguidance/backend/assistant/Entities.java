package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What a message names (design record, item U2): careers, by title or another name, and "the second one" resolved
 * against the careers the assistant last listed; skills from the vocabulary; KNQF levels. Found by matching text, with no
 * model call.
 *
 * @param namedCareerIds careers the message names, in the order it names them
 * @param ordinalCareerIds careers the message points to by place ("the second one", "both"), from the listed ones
 * @param skills skills of the vocabulary the message mentions
 * @param knqfLevels qualification levels the message mentions
 */
public record Entities(List<String> namedCareerIds, List<String> ordinalCareerIds, List<String> skills,
        List<Integer> knqfLevels) {

    static final Entities NONE = new Entities(List.of(), List.of(), List.of(), List.of());

    /** Careers by name first, then by place, each once. */
    public List<String> careerIds() {
        Set<String> all = new LinkedHashSet<>(namedCareerIds);
        all.addAll(ordinalCareerIds);
        return new ArrayList<>(all);
    }

    /** True when the message names a career in words, so a career in focus need not be added to the search. */
    public boolean namesCareer() {
        return !namedCareerIds.isEmpty();
    }
}
