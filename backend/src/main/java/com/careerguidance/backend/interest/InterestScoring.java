package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * How the interest check is scored and compared (Decision 83(b), (c)); plain arithmetic over plain values, no model and no network.
 *
 * <p>Each answer counts 0 to 4 (strongly dislike to strongly like) and a type's score is the sum of its five items, 0 to 20, as the
 * Mini-IP's report recommends for the five-point format. A <em>flat</em> profile, six equal scores, points nowhere (a student who
 * answered every item the same, or was rushed) and is never saved. A student is compared with an occupation as O*NET does in its
 * Career Returns (Lewis and Morris, 2025): the Pearson correlation of the student's six scores with the occupation's six interest
 * ratings, which compares the shapes and not the levels, so a student who likes everything a little more than another still gets the
 * same list.
 *
 * <p>Scores are always held in the order of {@link InterestType#values()}.
 */
public final class InterestScoring {

    private InterestScoring() {
    }

    /**
     * The six scores of a set of answers.
     *
     * @param answers one answer (0 to 4) for each of the instrument's items, in the items' order
     * @throws IllegalArgumentException for a wrong number of answers or an answer outside 0 to 4
     */
    public static int[] score(List<InterestItems.Item> items, int[] answers) {
        if (answers == null || answers.length != items.size()) {
            throw new IllegalArgumentException("Answer every one of the " + items.size() + " activities.");
        }
        int[] scores = new int[InterestType.values().length];
        for (int i = 0; i < items.size(); i++) {
            if (answers[i] < 0 || answers[i] > 4) {
                throw new IllegalArgumentException("Each answer must be one of the five choices.");
            }
            scores[items.get(i).type().ordinal()] += answers[i];
        }
        return scores;
    }

    /** Whether the six scores are equal, which no list can be made from. */
    public static boolean flat(int[] scores) {
        return Arrays.stream(scores).distinct().count() <= 1;
    }

    /**
     * The types the student leans towards most, strongest first (Decision 83(g)(3)): the two highest, or three when the second and
     * third tie. Types with equal scores are taken in O*NET's order.
     */
    public static List<InterestType> leaning(int[] scores) {
        List<InterestType> ranked = inOrder(scores);
        int take = scores[ranked.get(2).ordinal()] == scores[ranked.get(1).ordinal()] ? 3 : 2;
        return List.copyOf(ranked.subList(0, take));
    }

    /** The two strongest interests, for the sentence that says why a career is listed (Decision 83(g)(5)). */
    public static List<InterestType> strongest(int[] scores) {
        return List.copyOf(inOrder(scores).subList(0, 2));
    }

    private static List<InterestType> inOrder(int[] scores) {
        List<InterestType> ranked = new ArrayList<>(List.of(InterestType.values()));
        ranked.sort(Comparator.comparingInt((InterestType type) -> -scores[type.ordinal()]).thenComparingInt(Enum::ordinal));
        return ranked;
    }

    /**
     * Pearson's correlation of two profiles of six numbers; {@link Double#NaN} when either is flat (it has no shape to compare), so
     * such an occupation is never listed.
     */
    public static double correlation(int[] scores, double[] ratings) {
        double meanScores = Arrays.stream(scores).average().orElse(0);
        double meanRatings = Arrays.stream(ratings).average().orElse(0);
        double covariance = 0;
        double varianceScores = 0;
        double varianceRatings = 0;
        for (int i = 0; i < scores.length; i++) {
            double a = scores[i] - meanScores;
            double b = ratings[i] - meanRatings;
            covariance += a * b;
            varianceScores += a * a;
            varianceRatings += b * b;
        }
        // ratings are decimals: six equal ones leave a rounding crumb, not exactly zero
        if (varianceScores == 0 || varianceRatings < 1e-12) {
            return Double.NaN;
        }
        return covariance / Math.sqrt(varianceScores * varianceRatings);
    }
}
