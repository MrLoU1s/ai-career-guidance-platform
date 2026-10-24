package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.interest.CardAnswers;
import com.careerguidance.backend.interest.InterestCheckService;
import com.careerguidance.backend.interest.InterestItems;
import com.careerguidance.backend.interest.InterestProperties;
import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.interest.TaskCards;
import com.careerguidance.backend.recommendation.InterestRanking.PoolCareer;

/**
 * Which card the second part of the interest check shows next (Decision 89(b)). The client sends the 30 answers, the task cards it has
 * had answered, the title cards it has shown with the careers ticked, and whether the student pressed Finish now; the rule in
 * {@link InterestSelection} says what comes next. Nothing is stored and nothing is logged: the call is a function of its body, so a
 * student who leaves has left nothing behind (Decision 83(d)), and no student's answers can be read by another.
 */
public class InterestCardService {

    /** A task card as the screen shows it: "Would you enjoy this?" and these words. */
    public record TaskCardView(String id, String text) {
    }

    public record TitleCareerView(String careerId, String title) {
    }

    /** A title card: the careers KeSCO-2022 lists for the work the student said yes to, to tick any or none of. */
    public record TitleCardView(String unitGroup, List<TitleCareerView> careers) {
    }

    /** {@code next} is {@code task}, {@code title} or {@code done}; the card that goes with it is the only one present. */
    public record Next(String next, TaskCardView card, TitleCardView title) {

        static final Next DONE = new Next("done", null, null);
    }

    private final InterestItems instrument;
    private final OccupationInterests occupations;
    private final TaskCards taskCards;
    private final CareerRanking ranking;
    private final JdbcTemplate jdbc;
    private final InterestSelection.Limits limits;

    public InterestCardService(InterestItems instrument, OccupationInterests occupations, TaskCards taskCards, CareerRanking ranking,
            JdbcTemplate jdbc, InterestProperties properties) {
        this.instrument = instrument;
        this.occupations = occupations;
        this.taskCards = taskCards;
        this.ranking = ranking;
        this.jdbc = jdbc;
        InterestProperties.Cards cards = properties.cards();
        this.limits = new InterestSelection.Limits(cards.maxTaskCards(), cards.maxTitleCards(), cards.firstCards(), cards.minBeforeStop());
    }

    /**
     * @throws IllegalArgumentException the answers are not 30 choices of the five, or a card or a tick is not one this check offers,
     *         or there are more cards than the limits allow
     */
    public Next next(List<Integer> answers, List<InterestCheckService.CardAnswer> sentCards, List<InterestCheckService.Title> sentTitles,
            boolean finish) {
        int[] choices = answers == null ? null : answers.stream().mapToInt(answer -> answer == null ? -1 : answer).toArray();
        int[] scores = InterestScoring.score(instrument.items(), choices);

        Map<String, String> titleOf = new HashMap<>();
        Map<String, String> unitGroupOf = new HashMap<>();
        jdbc.query("SELECT career_id, title, kesco_code FROM career_records WHERE status = 'active'", rs -> {
            titleOf.put(rs.getString("career_id"), rs.getString("title"));
            unitGroupOf.put(rs.getString("career_id"), rs.getString("kesco_code").substring(0, 4));
        });

        Map<String, Integer> byUnitGroup = new LinkedHashMap<>();
        List<String> asked = new ArrayList<>();
        if (sentCards != null) {
            if (sentCards.size() > limits.maxTask()) {
                throw new IllegalArgumentException("There are at most " + limits.maxTask() + " task cards.");
            }
            for (InterestCheckService.CardAnswer card : sentCards) {
                TaskCards.Card known = card == null || card.id() == null ? null : taskCards.byId(card.id());
                if (known == null || byUnitGroup.containsKey(known.unitGroup())) {
                    throw new IllegalArgumentException("A task card is not one this check offers.");
                }
                if (card.answer() == null || card.answer() < -1 || card.answer() > 1) {
                    throw new IllegalArgumentException("Each task card is answered Yes, Not sure or No.");
                }
                byUnitGroup.put(known.unitGroup(), card.answer());
                asked.add(known.unitGroup());
            }
        }
        Set<String> ticked = new HashSet<>();
        List<String> titled = new ArrayList<>();
        if (sentTitles != null) {
            if (sentTitles.size() > limits.maxTitle()) {
                throw new IllegalArgumentException("There are at most " + limits.maxTitle() + " title cards.");
            }
            for (InterestCheckService.Title title : sentTitles) {
                if (title == null || title.unitGroup() == null || titled.contains(title.unitGroup())) {
                    throw new IllegalArgumentException("A title card is not one this check offers.");
                }
                titled.add(title.unitGroup());
                for (String career : title.careers() == null ? List.<String>of() : title.careers()) {
                    if (career == null || !title.unitGroup().equals(unitGroupOf.get(career)) || !ticked.add(career)) {
                        throw new IllegalArgumentException("A career ticked on a title card is not one of that card's careers.");
                    }
                }
            }
        }

        if (InterestScoring.flat(scores)) {
            return Next.DONE;
        }
        List<PoolCareer> pool = InterestRanking.pool(scores, occupations.all(), unitGroupOf, ranking.rules().poolSize());
        InterestSelection.Step step = InterestSelection.next(pool, new CardAnswers(byUnitGroup, ticked), asked, titled,
                taskCards.unitGroups(), finish, limits, ranking.rules().topN(), ranking.rules().maxPerUnitGroup());
        return switch (step.kind()) {
            case TASK -> {
                TaskCards.Card card = taskCards.ofUnitGroup(step.unitGroup());
                yield new Next("task", new TaskCardView(card.cardId(), card.text()), null);
            }
            case TITLE -> new Next("title", null, new TitleCardView(step.unitGroup(),
                    step.careers().stream().map(id -> new TitleCareerView(id, titleOf.get(id))).toList()));
            case DONE -> Next.DONE;
        };
    }
}
