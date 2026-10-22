package com.careerguidance.backend.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.careerguidance.backend.interest.InterestItems;

import tools.jackson.databind.json.JsonMapper;

/**
 * The source credits the knowledge base's licences require (Decision 48(f)): the attribution text of every
 * source that asks for one and is used anywhere in the knowledge base. Each "Retrieved from:" line links here,
 * which is how the OGL ("including or linking to") and CC BY 4.0 (§3(a)(2)) conditions are met.
 *
 * <p>A source is used if a document cites it in the register, or if a careers field cites it in
 * {@code provenance.csv}, which is how O*NET and KeSCO reach the generated career profiles, whose register
 * rows list no source of their own. Read from {@code sources.csv}, never typed here.
 */
public final class SourceCredits {

    public record Credit(String sourceId, String name, String attribution) {
    }

    private final List<Credit> credits;

    SourceCredits(List<Credit> credits) {
        this.credits = List.copyOf(credits);
    }

    public List<Credit> all() {
        return credits;
    }

    public static SourceCredits load(Path datasetsDir) {
        try {
            Set<String> used = new LinkedHashSet<>();
            for (Map<String, String> row : Csv.read(Files.readString(datasetsDir.resolve("knowledge-base/documents.csv")))) {
                for (String source : row.get("sources").split(";")) {
                    if (!source.isBlank()) {
                        used.add(source.strip());
                    }
                }
            }
            for (Map<String, String> row : Csv.read(Files.readString(datasetsDir.resolve("provenance.csv")))) {
                used.add(row.get("source_id").strip());
            }
            // The interest check shows the Mini-IP's items word for word under CC BY-ND 4.0 (Decision 83(a)): its source is used by
            // the application itself, not by a document or a careers field, and its attribution belongs on this page too.
            if (Files.exists(datasetsDir.resolve(InterestItems.FILE))) {
                used.add(InterestItems.load(datasetsDir, JsonMapper.builder().build()).sourceId());
            }
            List<Map<String, String>> sources = Csv.read(Files.readString(datasetsDir.resolve("sources.csv")));
            return build(used, sources);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the source register under " + datasetsDir, e);
        }
    }

    static SourceCredits build(Set<String> used, List<Map<String, String>> sources) {
        List<Credit> credits = sources.stream()
                .filter(s -> used.contains(s.get("source_id")))
                .filter(s -> "true".equalsIgnoreCase(s.get("attribution_required")))
                .map(s -> new Credit(s.get("source_id"), s.get("name"), s.get("attribution_text")))
                .sorted(Comparator.comparing(Credit::name))
                .toList();
        for (Credit credit : credits) {
            if (credit.attribution() == null || credit.attribution().isBlank()) {
                throw new IllegalStateException("source " + credit.sourceId() + " requires attribution but sources.csv "
                        + "gives no attribution_text");
            }
            if (credit.attribution().contains("[Your name")) {
                throw new IllegalStateException("source " + credit.sourceId() + "'s attribution_text still carries a "
                        + "template placeholder; complete it before it is shown");
            }
        }
        return new SourceCredits(credits);
    }
}
