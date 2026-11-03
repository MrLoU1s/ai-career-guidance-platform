package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The fused ranking of the main list (Decision 94 options 4, 5 and 7; v2 plan 6.12): plain arithmetic over plain values, with no model
 * and no network, so the same data always gives the same list.
 *
 * <p><b>Fusion.</b> Each signal is an order of career identifiers, nearest first: the text match of everything the student confirmed,
 * the interest check's correlation (careers with a negative correlation are not in it), and closeness to the careers the student marked
 * "Interested". A signal the student has no data for is empty and adds nothing. Reciprocal rank fusion (Cormack, Clarke and Buettcher,
 * 2009) needs no weights: a career's score is the sum over the signals that place it of {@code 1/(k + place)}. Ties go to the text
 * match's place, then to the identifier. The score orders the list and is dropped; no response carries it.
 *
 * <p><b>Rules.</b> A career the student marked "Not for me", or that a kept decision rules out, leaves the list before the cap. The cap
 * of Decision 78 is applied after the merge.
 *
 * <p><b>Something different.</b> The first career by the interest signal whose KeSCO sub-major group is none of the list's, and that
 * the student has not ruled out: a direction the list did not show, with no fit wording.
 */
final class FusedRanking {

    private FusedRanking() {
    }

    /** One fused career: the identifier and, for storage only, its fused score. */
    record Fused(String careerId, double score) {
    }

    /**
     * The careers in fused order.
     *
     * @param text every active career by the text match, nearest first; it names every career the list may hold
     * @param interest careers by the interest check's correlation, best first; empty with no result
     * @param interested careers by closeness to those marked "Interested", nearest first; empty with none marked
     */
    static List<Fused> fuse(List<String> text, List<String> interest, List<String> interested, int k) {
        Map<String, Double> score = new HashMap<>();
        Map<String, Integer> textPlace = new HashMap<>();
        for (int i = 0; i < text.size(); i++) {
            textPlace.putIfAbsent(text.get(i), i + 1);
        }
        for (List<String> signal : List.of(text, interest, interested)) {
            Set<String> seen = new HashSet<>();
            int place = 0;
            for (String id : signal) {
                if (textPlace.containsKey(id) && seen.add(id)) {
                    score.merge(id, 1.0 / (k + ++place), Double::sum);
                }
            }
        }
        List<Fused> fused = new ArrayList<>();
        score.forEach((id, s) -> fused.add(new Fused(id, s)));
        fused.sort(Comparator.comparingDouble((Fused f) -> -f.score())
                .thenComparingInt(f -> textPlace.get(f.careerId()))
                .thenComparing(Fused::careerId));
        return List.copyOf(fused);
    }

    /**
     * The fused order with each facet the student kept about work they would rather avoid pushing the careers close to it down
     * (Decision 102(a), R-1): {@code weight/(k + place)} is taken off each career's score, its place being its place under that
     * facet among the careers fused (a career the order does not name comes last). An against facet never adds to any score. The
     * order is then re-sorted, ties as {@link #fuse} breaks them.
     *
     * @param text the text order {@link #fuse} was given, for its tie-break
     */
    static List<Fused> demoted(List<Fused> fused, List<InterestRanking.AgainstOrder> against, List<String> text, int k) {
        if (against.isEmpty()) {
            return fused;
        }
        Map<String, Double> score = new HashMap<>();
        fused.forEach(f -> score.put(f.careerId(), f.score()));
        for (InterestRanking.AgainstOrder avoid : against) {
            Set<String> seen = new HashSet<>();
            int place = 0;
            for (String id : avoid.careerIds()) {
                if (score.containsKey(id) && seen.add(id)) {
                    score.merge(id, -avoid.weight() / (k + ++place), Double::sum);
                }
            }
            int last = place + 1;
            for (Fused f : fused) {
                if (!seen.contains(f.careerId())) {
                    score.merge(f.careerId(), -avoid.weight() / (k + last), Double::sum);
                }
            }
        }
        Map<String, Integer> textPlace = new HashMap<>();
        for (int i = 0; i < text.size(); i++) {
            textPlace.putIfAbsent(text.get(i), i + 1);
        }
        List<Fused> out = new ArrayList<>();
        score.forEach((id, s) -> out.add(new Fused(id, s)));
        out.sort(Comparator.comparingDouble((Fused f) -> -f.score())
                .thenComparingInt(f -> textPlace.getOrDefault(f.careerId(), Integer.MAX_VALUE))
                .thenComparing(Fused::careerId));
        return List.copyOf(out);
    }

    /** The fused order without the careers the student refused. */
    static List<Fused> without(List<Fused> fused, Collection<String> refused) {
        Set<String> out = Set.copyOf(refused);
        return fused.stream().filter(f -> !out.contains(f.careerId())).toList();
    }

    private static final Pattern CLAUSE = Pattern.compile("[.,;!?]|\\bbut\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    /**
     * The careers a student's kept decisions rule out (option 5): in each clause of a decision, a career title (or the title plus s)
     * named after one of the cue's words. A title inside a longer title named at the same place counts as the longer one only
     * ("critical care nurse" rules out Critical Care Nurse, not Nurse). A title named before the cue, or in another clause, is not
     * ruled out ("I want to be a doctor, not a nurse" rules out Nurse only).
     *
     * @param titles each active career's title by identifier
     */
    static Set<String> ruledOut(List<String> decisions, Map<String, String> titles, Pattern cue) {
        Set<String> out = new LinkedHashSet<>();
        for (String decision : decisions) {
            for (String clause : CLAUSE.split(decision.toLowerCase(Locale.ROOT))) {
                Matcher said = cue.matcher(clause);
                if (!said.find()) {
                    continue;
                }
                String after = clause.substring(said.end());
                List<int[]> spans = new ArrayList<>();
                List<String> ids = new ArrayList<>();
                titles.forEach((id, title) -> {
                    // Singular or plural: a few of the dataset's titles are plural ("Physicists", "Orthodontists").
                    String base = title.toLowerCase(Locale.ROOT);
                    base = base.endsWith("s") && !base.endsWith("ss") ? base.substring(0, base.length() - 1) : base;
                    Matcher named = Pattern.compile("\\b" + Pattern.quote(base) + "s?\\b",
                            Pattern.UNICODE_CHARACTER_CLASS).matcher(after);
                    while (named.find()) {
                        spans.add(new int[] {named.start(), named.end()});
                        ids.add(id);
                    }
                });
                for (int i = 0; i < spans.size(); i++) {
                    boolean inside = false;
                    for (int j = 0; j < spans.size(); j++) {
                        int[] a = spans.get(i);
                        int[] b = spans.get(j);
                        if (i != j && b[0] <= a[0] && a[1] <= b[1] && (b[1] - b[0]) > (a[1] - a[0])) {
                            inside = true;
                            break;
                        }
                    }
                    if (!inside) {
                        out.add(ids.get(i));
                    }
                }
            }
        }
        return out;
    }

    /**
     * The "something different" career (option 7), or null: the first career of the interest order whose KeSCO sub-major group (the
     * code's first two digits) no listed career shares, that is not listed and that the student has not refused.
     */
    static String different(List<String> interest, List<String> listed, Collection<String> refused, Map<String, String> subMajorOf) {
        Set<String> groups = new HashSet<>();
        for (String id : listed) {
            groups.add(subMajorOf.get(id));
        }
        for (String id : interest) {
            String group = subMajorOf.get(id);
            if (group != null && !groups.contains(group) && !listed.contains(id) && !refused.contains(id)) {
                return id;
            }
        }
        return null;
    }
}
