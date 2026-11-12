package com.careerguidance.backend.picture;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The student's picture said in its own kinds of work (Decision 141(b)): the kinds they want most and the kinds they would rather
 * avoid, by the net weight of their entries, as labels and never numbers. The assistant's interest tool and the student block read
 * this in place of the retired six-type summary, which was empty for most students of the adaptive check and made the assistant say the
 * check "leaned towards no kind of work more than another" while the picture held a dozen entries.
 */
public final class PictureSummary {

    private PictureSummary() {
    }

    /** The kinds the picture wants, strongest first, at most {@code n}; empty when it wants nothing. */
    public static List<String> wanted(StudentPicture.Picture picture, WorkKinds kinds, int n) {
        return ranked(picture, kinds, n, true);
    }

    /** The kinds the picture would rather avoid, strongest first, at most {@code n}; empty when it avoids nothing. */
    public static List<String> avoided(StudentPicture.Picture picture, WorkKinds kinds, int n) {
        return ranked(picture, kinds, n, false);
    }

    private static List<String> ranked(StudentPicture.Picture picture, WorkKinds kinds, int n, boolean positive) {
        double[] net = PictureScorer.weights(picture.work(), kinds).net();
        List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < net.length; i++) {
            if (positive ? net[i] > 0 : net[i] < 0) {
                indexes.add(i);
            }
        }
        indexes.sort(Comparator.comparingDouble((Integer i) -> -Math.abs(net[i])).thenComparingInt(i -> i));
        List<String> labels = new ArrayList<>();
        for (int i : indexes.subList(0, Math.min(n, indexes.size()))) {
            labels.add(kinds.kinds().get(i).label());
        }
        return List.copyOf(labels);
    }
}
