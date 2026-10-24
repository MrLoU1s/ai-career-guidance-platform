package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.transaction.support.TransactionTemplate;

/**
 * Saving a finished interest check (Decision 83(c); Decision 89(d)): the six sums, the answers to the task cards and the ticks on the
 * title cards, replaced together in one transaction, and the anonymous pilot row if the server's setting is on and the student ticked
 * the box. The answer to each of the 30 items is scored and then dropped, as before; only the pilot row ever holds them, and it holds
 * no user. Everything it refuses is refused before anything is written.
 */
public class InterestCheckService {

    /** @param answer a card's answer as the client sent it (-1, 0 or 1) */
    public record CardAnswer(String id, Integer answer) {
    }

    /** @param careers the careers ticked on the title card of this unit group */
    public record Title(String unitGroup, List<String> careers) {
    }

    /** What the screen sends on Finish; {@code pilot} is the box, which starts unticked. */
    public record Submission(List<Integer> answers, List<CardAnswer> cards, List<Title> titles, boolean pilot) {
    }

    private final InterestItems instrument;
    private final TaskCards taskCards;
    private final InterestResults results;
    private final InterestCards cards;
    private final InterestPilot pilot;
    private final InterestProperties.Cards limits;
    private final TransactionTemplate tx;

    public InterestCheckService(InterestItems instrument, TaskCards taskCards, InterestResults results, InterestCards cards,
            InterestPilot pilot, InterestProperties properties, TransactionTemplate tx) {
        this.instrument = instrument;
        this.taskCards = taskCards;
        this.results = results;
        this.cards = cards;
        this.pilot = pilot;
        this.limits = properties.cards();
        this.tx = tx;
    }

    /**
     * Scores the answers and keeps the result with its cards in place of any earlier one. A flat profile saves nothing and gets no
     * cards (Decision 83(c)), and any earlier result is as it was.
     *
     * @return the saved result, or empty for a flat profile
     * @throws IllegalArgumentException the answers are not 30 choices of the five, or a card or a tick is not one this check offers,
     *         or there are more than the limits allow; nothing was saved
     */
    public Optional<InterestResults.Result> save(long userId, Submission submission) {
        int[] answers = submission.answers() == null ? null
                : submission.answers().stream().mapToInt(answer -> answer == null ? -1 : answer).toArray();
        int[] scores = InterestScoring.score(instrument.items(), answers);
        List<InterestCards.TaskAnswer> tasks = validTasks(submission.cards());
        List<InterestCards.TitleTicks> titles = validTitles(submission.titles());
        if (InterestScoring.flat(scores)) {
            return Optional.empty();
        }
        Map<String, Integer> byCard = new LinkedHashMap<>();
        tasks.forEach(task -> byCard.put(task.cardId(), task.answer()));
        return Optional.of(tx.execute(status -> {
            InterestResults.Result saved = results.save(userId, scores, instrument.instrument(), instrument.scale());
            cards.replace(userId, tasks, titles);
            if (submission.pilot()) {
                pilot.add(instrument.instrument(), answers, byCard);
            }
            return saved;
        }));
    }

    private List<InterestCards.TaskAnswer> validTasks(List<CardAnswer> sent) {
        List<InterestCards.TaskAnswer> tasks = new ArrayList<>();
        if (sent == null) {
            return tasks;
        }
        if (sent.size() > limits.maxTaskCards()) {
            throw new IllegalArgumentException("There are at most " + limits.maxTaskCards() + " task cards.");
        }
        Set<String> seen = new HashSet<>();
        for (CardAnswer card : sent) {
            if (card == null || card.id() == null || taskCards.byId(card.id()) == null || !seen.add(card.id())) {
                throw new IllegalArgumentException("A task card is not one this check offers.");
            }
            if (card.answer() == null || card.answer() < -1 || card.answer() > 1) {
                throw new IllegalArgumentException("Each task card is answered Yes, Not sure or No.");
            }
            tasks.add(new InterestCards.TaskAnswer(card.id(), card.answer()));
        }
        return tasks;
    }

    private List<InterestCards.TitleTicks> validTitles(List<Title> sent) {
        List<InterestCards.TitleTicks> titles = new ArrayList<>();
        if (sent == null) {
            return titles;
        }
        if (sent.size() > limits.maxTitleCards()) {
            throw new IllegalArgumentException("There are at most " + limits.maxTitleCards() + " title cards.");
        }
        Set<String> groups = new HashSet<>();
        Set<String> careers = new HashSet<>();
        for (Title title : sent) {
            if (title == null || title.unitGroup() == null || !groups.add(title.unitGroup())) {
                throw new IllegalArgumentException("A title card is not one this check offers.");
            }
            List<String> ticked = title.careers() == null ? List.of() : title.careers();
            for (String career : ticked) {
                // a tick must be an active career of the title card's own unit group
                if (career == null || !careers.add(career)
                        || !cards.unitGroupOfActive(career).filter(title.unitGroup()::equals).isPresent()) {
                    throw new IllegalArgumentException("A career ticked on a title card is not one of that card's careers.");
                }
            }
            titles.add(new InterestCards.TitleTicks(title.unitGroup(), List.copyOf(ticked)));
        }
        return titles;
    }
}
