package com.careerguidance.backend.picture;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one scorer every list reads (Decision 102, R-4, N-5; v2 plan 6.20, item 6B.5): plain arithmetic over the student's picture and
 * each career's, with no model and no network, so the same picture and the same careers always give the same order.
 *
 * <p><b>The work wanted.</b> The student's work entries are summed into one weight per kind of work: positive for work they want,
 * negative for work they would rather avoid, a strong entry counting 1 and a mild one 0.5, times its source's weight
 * ({@link StudentPicture.Source#weight()}). A career's want score is {@code sum over kinds of weight x the career's value}, divided by
 * the sum of the weights of the entries for work wanted (so at most 1 whatever their number). An entry against a kind leaves that
 * divisor alone, even on a kind the student also wants, and
 * takes from every career in proportion to how much of that kind it has, so it never raises any career's score, and never lifts a
 * career that has more of that kind above one that has less, with or without what the student brings (R-9's rule, true by
 * construction).
 *
 * <p><b>What the student brings</b> (programme, courses, skills and the facts read from their words) is a text match the caller makes,
 * put on 0 to 1. Since Decision 141 it counts beside the work wanted, not only between near-equals: the score is the want score at
 * {@code 1 - BRING_WEIGHT} plus the text match at {@link #BRING_WEIGHT}, so a final-year computer science student with software skills
 * is not ranked as a biologist because their interests list leans that way (Decision 102 N-5 superseded). With no work entries the order
 * is the text match's alone; with no text match, the work wanted's alone (N-1).
 *
 * <p><b>One source, one voice per kind</b> (Decision 141): the entries the profile's interests list gives a kind are summed and then
 * capped at one strong entry's weight, so a long list of one theme cannot outvote the programme and every other source.
 *
 * <p><b>Ties</b> (N-6) go to the career whose picture is closer to the student's in shape (the cosine of the two), then to the larger
 * values kind by kind in the kinds' order. The import refuses two identical pictures, so this order is total and no tie is ever broken
 * by a career's identifier.
 */
public final class PictureScorer {

    /**
     * The share of a career's score that what the student brings takes when they have said what work they want (Decision 141; it was
     * 0.05 under Decision 102 N-5, a tie-breaker only). The rest is the work wanted.
     */
    public static final double BRING_WEIGHT = 0.35;

    private PictureScorer() {
    }

    /** One scored career; the scores order the list and are dropped (FR-04's non-outputs: no response carries them). */
    public record Scored(String careerId, double want, double bring, double score) {
    }

    /**
     * The student's weights: for each kind of work the sum of their work entries' signed weights ({@code net}), and the sum of the
     * weights of the entries for work they want ({@code wanted}), before any entry against is taken off. The want score is divided by
     * {@code wanted}, which no entry against can change, so an entry against only ever takes away.
     */
    public record Weights(double[] net, double wanted) {

        /** Weights given directly, {@code wanted} being the positive part of each. */
        public static Weights of(double[] net) {
            double wanted = 0;
            for (double w : net) {
                wanted += Math.max(w, 0);
            }
            return new Weights(net, wanted);
        }

        /** True when the student has any work entry at all. */
        public boolean any() {
            if (wanted > 0) {
                return true;
            }
            for (double w : net) {
                if (w != 0) {
                    return true;
                }
            }
            return false;
        }

        double divisor() {
            return wanted > 0 ? wanted : 1;
        }
    }

    /** The student's weights, from their work entries. */
    public static Weights weights(List<StudentPicture.Entry> work, WorkKinds kinds) {
        double[] w = new double[kinds.size()];
        double[] fromInterests = new double[kinds.size()];
        double wanted = 0;
        for (StudentPicture.Entry e : work) {
            int i = e.type() == StudentPicture.Type.WORK ? kinds.indexOf(e.kind()) : -1;
            if (i < 0) {
                continue;
            }
            if (e.source() == StudentPicture.Source.INTERESTS) {
                fromInterests[i] += e.weight();
            } else {
                w[i] += e.weight();
                wanted += Math.max(e.weight(), 0);
            }
        }
        // Decision 141: the interests list speaks once per kind, at most one strong entry's worth either way
        double cap = StudentPicture.Source.INTERESTS.weight();
        for (int i = 0; i < w.length; i++) {
            double capped = Math.max(-cap, Math.min(cap, fromInterests[i]));
            w[i] += capped;
            wanted += Math.max(capped, 0);
        }
        return new Weights(w, wanted);
    }

    /**
     * The want score of one career, 0 when the student has no work entry: the weighted sum divided by the weights of the entries for
     * work they want (1 when they want nothing, only avoid). An entry against a kind never changes the divisor: it only takes from each
     * career in proportion to that career's value, so no career with more of the kind ever passes one with less.
     */
    public static double want(Weights weights, double[] picture) {
        double total = 0;
        for (int i = 0; i < weights.net().length; i++) {
            total += weights.net()[i] * picture[i];
        }
        return total / weights.divisor();
    }

    /**
     * Every career in {@code pictures} not in {@code without}, best first.
     *
     * @param bring each career's closeness to what the student brings, any scale (put on 0 to 1 here); empty for none
     */
    public static List<Scored> rank(Weights weights, Map<String, double[]> pictures, Map<String, Double> bring,
            Collection<String> without) {
        Set<String> out = Set.copyOf(without);
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (Map.Entry<String, Double> b : bring.entrySet()) {
            if (pictures.containsKey(b.getKey())) {
                low = Math.min(low, b.getValue());
                high = Math.max(high, b.getValue());
            }
        }
        boolean anyWant = weights.any();
        List<Scored> scored = new ArrayList<>();
        for (Map.Entry<String, double[]> career : pictures.entrySet()) {
            if (out.contains(career.getKey())) {
                continue;
            }
            double want = want(weights, career.getValue());
            Double raw = bring.get(career.getKey());
            double b = raw == null || high <= low ? 0 : (raw - low) / (high - low);
            double score = anyWant ? (1 - BRING_WEIGHT) * want + BRING_WEIGHT * b : b;
            scored.add(new Scored(career.getKey(), want, b, score));
        }
        scored.sort(order(weights.net(), pictures));
        return List.copyOf(scored);
    }

    /** Best score first, then the closer shape, then the larger values kind by kind: never the identifier. */
    static Comparator<Scored> order(double[] weights, Map<String, double[]> pictures) {
        return Comparator.comparingDouble((Scored s) -> -s.score())
                .thenComparingDouble(s -> -cosine(weights, pictures.get(s.careerId())))
                .thenComparing((a, b) -> compareValues(pictures.get(b.careerId()), pictures.get(a.careerId())));
    }

    static double cosine(double[] a, double[] b) {
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
    }

    private static int compareValues(double[] a, double[] b) {
        for (int i = 0; i < a.length; i++) {
            int c = Double.compare(a[i], b[i]);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    /**
     * The kinds of work that most make a career suit what the student wants, strongest first: the kinds they want, by weight times
     * the career's value, at most {@code n}, and only those the career has more of than most jobs (a value of at least
     * {@link #NAMED_AT_LEAST}). A kind they would rather avoid is never one (R-1, R-7).
     */
    public static List<WorkKinds.Kind> matching(Weights wanted, double[] picture, WorkKinds kinds, int n) {
        double[] weights = wanted.net();
        List<Integer> named = new ArrayList<>();
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] > 0 && picture[i] >= NAMED_AT_LEAST) {
                named.add(i);
            }
        }
        named.sort(Comparator.comparingDouble((Integer i) -> -weights[i] * picture[i]).thenComparingInt(i -> i));
        return named.subList(0, Math.min(n, named.size())).stream().map(i -> kinds.kinds().get(i)).toList();
    }

    /** A career must have more of a kind than half of all jobs for the kind to be named as a reason. */
    public static final double NAMED_AT_LEAST = 0.5;
}
