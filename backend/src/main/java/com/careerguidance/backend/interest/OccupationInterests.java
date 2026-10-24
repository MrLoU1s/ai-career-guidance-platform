package com.careerguidance.backend.interest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.knowledge.Csv;

/**
 * What O*NET says each career's occupation is like, in interest terms (Decision 83(b)): the six ratings on the Occupational
 * Interests scale and up to three high-point codes, read at start-up from {@code datasets/occupation-interests.csv}. The file is
 * generated from O*NET 31.0 by {@code tools/occupation_interests.py} for the careers whose skills come from one occupation, and, since
 * Decision 89(f), for a career whose skills merge several (today Special Needs Teacher), whose row is the mean of theirs. A student's
 * scores are compared with the ratings and the high-point codes give the reason a career is listed.
 */
public final class OccupationInterests {

    public static final String FILE = "occupation-interests.csv";

    /**
     * @param ratings the six OI ratings (1 to 7) in the order of {@link InterestType#values()}
     * @param highPoints the occupation's own high-point codes, strongest first; one to three of them
     */
    public record Occupation(String careerId, String soc, String socTitle, double[] ratings, List<InterestType> highPoints) {

        public Occupation {
            ratings = ratings.clone();
            highPoints = List.copyOf(highPoints);
        }

        @Override
        public double[] ratings() {
            return ratings.clone();
        }

        /**
         * Whether the career's skills were merged from several occupations (Decision 89(f)): its {@code soc} then holds their codes
         * joined by "+", and its ratings are their mean. Such a career is described by "the closest occupations it describes".
         */
        public boolean merged() {
            return soc.contains("+");
        }
    }

    private static final String[] RATING_COLUMNS = {"oi_r", "oi_i", "oi_a", "oi_s", "oi_e", "oi_c"};

    private final Map<String, Occupation> byCareer;

    public OccupationInterests(List<Occupation> occupations) {
        Map<String, Occupation> found = new LinkedHashMap<>();
        for (Occupation occupation : occupations) {
            if (found.put(occupation.careerId(), occupation) != null) {
                throw new IllegalStateException(FILE + ": " + occupation.careerId() + " appears twice");
            }
        }
        this.byCareer = Map.copyOf(found);
    }

    public static OccupationInterests load(Path datasetsDir) {
        Path file = datasetsDir.resolve(FILE);
        List<Map<String, String>> rows;
        try {
            rows = Csv.read(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.knowledge-base.datasets-dir (APP_DATASETS_DIR)", e);
        }
        List<Occupation> occupations = new ArrayList<>();
        for (Map<String, String> row : rows) {
            double[] ratings = new double[RATING_COLUMNS.length];
            for (int i = 0; i < ratings.length; i++) {
                ratings[i] = Double.parseDouble(row.get(RATING_COLUMNS[i]));
            }
            List<InterestType> high = new ArrayList<>();
            for (String column : new String[] {"ih1", "ih2", "ih3"}) {
                InterestType type = InterestType.ofCodeOrNull(row.get(column));
                if (type != null) {
                    high.add(type);
                }
            }
            if (high.isEmpty()) {
                throw new IllegalStateException(FILE + ": " + row.get("career_id") + " has no high-point code");
            }
            occupations.add(new Occupation(row.get("career_id"), row.get("soc"), row.get("soc_title"), ratings, high));
        }
        return new OccupationInterests(occupations);
    }

    /** The occupation behind a career, or null when the career has none of its own. */
    public Occupation of(String careerId) {
        return byCareer.get(careerId);
    }

    public java.util.Collection<Occupation> all() {
        return byCareer.values();
    }
}
