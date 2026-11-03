package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.memory.MemoryStore;

/**
 * Saving a finished interest check (Decision 83(c); Decision 95(c)): the six sums and the facets the student kept from the say-back,
 * replaced together in one transaction, a copy of each kept facet in memory when memory is on, and the anonymous pilot row if the
 * server's setting is on and the student ticked the box. The answer to each of the 30 items is scored and then dropped, as before;
 * the answers to the adaptive questions never reach the server's storage at all. Everything it refuses is refused before anything
 * is written.
 */
public class InterestCheckService {

    /**
     * A facet the student kept, in the model's words or their own edit of them, with the direction and strength the model wrote for
     * it (Decision 102(a)). The label is kept only for the model's own words: an edited facet is stored unlabelled and labelled by
     * the labelling job, since the student may have changed what it says.
     */
    public record KeptFacet(String text, boolean edited, InterestFacets.Label label) {

        public KeptFacet(String text, boolean edited) {
            this(text, edited, null);
        }
    }

    /**
     * What the screen sends on Finish. {@code facets} is null when the check ended without a say-back (the student skipped the
     * questions, or the model could not be reached): the facets the student had are then left as they were. An empty list is a
     * say-back where the student kept none, which replaces them with none. {@code pilot} is the box, which starts unticked.
     */
    public record Submission(List<Integer> answers, List<KeptFacet> facets, boolean pilot) {
    }

    /** The saved result and the facets kept with it. */
    public record Saved(InterestResults.Result result, List<String> facets) {
    }

    private final InterestItems instrument;
    private final InterestResults results;
    private final InterestFacets facets;
    private final MemoryStore memory;
    private final InterestPilot pilot;
    private final InterestProperties.Questions limits;
    private final TransactionTemplate tx;

    public InterestCheckService(InterestItems instrument, InterestResults results, InterestFacets facets, MemoryStore memory,
            InterestPilot pilot, InterestProperties properties, TransactionTemplate tx) {
        this.instrument = instrument;
        this.results = results;
        this.facets = facets;
        this.memory = memory;
        this.pilot = pilot;
        this.limits = properties.questions();
        this.tx = tx;
    }

    /**
     * Scores the answers and keeps the result with the kept facets in place of any earlier one. A flat profile saves nothing (Decision
     * 83(c)), and any earlier result is as it was.
     *
     * @return the saved result, or empty for a flat profile
     * @throws IllegalArgumentException the answers are not 30 choices of the five, or a facet is empty or too long, or there are more
     *         than a say-back offers; nothing was saved
     */
    public Optional<Saved> save(long userId, Submission submission) {
        int[] answers = submission.answers() == null ? null
                : submission.answers().stream().mapToInt(answer -> answer == null ? -1 : answer).toArray();
        int[] scores = InterestScoring.score(instrument.items(), answers);
        List<KeptFacet> kept = validFacets(submission.facets());
        if (InterestScoring.flat(scores)) {
            return Optional.empty();
        }
        return Optional.of(tx.execute(status -> {
            InterestResults.Result saved = results.save(userId, scores, instrument.instrument(), instrument.scale());
            List<String> now = kept == null ? facets.texts(userId)
                    : facets.replaceKept(userId, kept.stream().map(f -> new InterestFacets.Kept(f.text(), f.edited() ? null : f.label()))
                            .toList());
            if (kept != null) {
                List<MemoryStore.KeptInterest> items = new ArrayList<>();
                for (KeptFacet facet : kept) {
                    items.add(new MemoryStore.KeptInterest(InterestFacets.clean(facet.text()), facet.edited()));
                }
                memory.keepInterests(userId, items, MemoryStore.INTEREST_CHECK, true);
            }
            if (submission.pilot()) {
                pilot.add(instrument.instrument(), answers);
            }
            return new Saved(saved, now);
        }));
    }

    /** Deletes the student's result and their facets, in one transaction; whether there was a result. */
    public boolean delete(long userId) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            facets.deleteAll(userId);
            return results.delete(userId);
        }));
    }

    private List<KeptFacet> validFacets(List<KeptFacet> sent) {
        if (sent == null) {
            return null;
        }
        if (sent.size() > limits.maxFacets()) {
            throw new IllegalArgumentException("A say-back offers at most " + limits.maxFacets() + " things to keep.");
        }
        List<KeptFacet> kept = new ArrayList<>();
        for (KeptFacet facet : sent) {
            String text = facet == null ? "" : InterestFacets.clean(facet.text());
            if (text.isEmpty() || facet.text().strip().length() > InterestFacets.MAX_CONTENT) {
                throw new IllegalArgumentException("Each thing you keep needs a few words, and at most " + InterestFacets.MAX_CONTENT
                        + " characters.");
            }
            kept.add(new KeptFacet(text, facet.edited(), facet.label()));
        }
        return kept;
    }
}
