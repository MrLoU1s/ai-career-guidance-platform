package com.careerguidance.backend.interest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import com.careerguidance.backend.knowledge.Csv;

/**
 * The attribution CC BY-ND 4.0 asks of whoever shows the Mini-IP's items (Decision 83(a)), as the source register states it: the
 * words of the instrument's {@code attribution_text}, which the interest check shows at the foot of its screen and the credits page
 * shows beside the other sources. One place holds the words, {@code sources.csv}; a register row that is missing, or gives no
 * attribution, stops the backend at start-up, as the credits page does for any source that asks for one.
 */
public record InterestAttribution(String text) {

    public static InterestAttribution load(Path datasetsDir, String sourceId) {
        Path file = datasetsDir.resolve("sources.csv");
        try {
            for (Map<String, String> row : Csv.read(Files.readString(file))) {
                if (sourceId.equals(row.get("source_id"))) {
                    String text = row.get("attribution_text");
                    if (text == null || text.isBlank() || !"true".equalsIgnoreCase(row.get("attribution_required"))) {
                        throw new IllegalStateException("source " + sourceId + " in sources.csv must require attribution and give it");
                    }
                    return new InterestAttribution(text);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
        throw new IllegalStateException("sources.csv has no row for source " + sourceId + ", the interest check's licence");
    }
}
