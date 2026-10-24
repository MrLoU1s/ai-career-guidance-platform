package com.careerguidance.backend.interest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The interest check (Decisions 83 and 89; where-to-start plan, Phase 2), student only. The result is always the caller's own: the
 * student comes from the token's subject, never from the request, so no student can read, replace or delete another's (NFR-05, DR-08).
 * A client sends the answers to the 30 activities and the answers to the task cards, and the server scores the first; only the six
 * sums, the card answers and the date are kept, never an answer to an activity (the pilot row, when the setting is on and the student
 * ticked its box, is the one exception, and it holds no user). There is no call to read another student's result, to list results,
 * or to export one: no requirement covers one.
 */
@RestController
@RequestMapping("/api/interests")
@PreAuthorize("hasRole('STUDENT')")
public class InterestController {

    /** The activities as the screen shows them, one at a time: their words and position only, never their type. */
    public record ItemView(int position, String text) {
    }

    public record AnswerView(int score, String label) {
    }

    /**
     * The check: its activities, its five answers, and the attribution its licence requires and the licence's address (shown at the
     * screen's foot). {@code pilotEnabled} is the server's setting: the box at the end of the check is shown only while it is on.
     */
    public record CheckView(String instrument, String attribution, String licenceUrl, boolean pilotEnabled, List<ItemView> items,
            List<AnswerView> answers) {
    }

    public record ScoreView(String type, String label, int score) {
    }

    /** A task the student answered, with the card's words. */
    public record TaskView(String cardId, String text) {
    }

    /** The tasks the student said they would enjoy and would not (Not sure is not shown), for the Profile panel. */
    public record TasksView(List<TaskView> yes, List<TaskView> no) {
    }

    /** The six scores out of {@code outOf}, in O*NET's order, when they were taken, and the tasks answered Yes and No. */
    public record ResultView(Instant takenAt, int outOf, List<ScoreView> scores, TasksView tasks) {
    }

    /** One card answer: {@code id} is the card's identifier, {@code answer} -1 (No), 0 (Not sure) or 1 (Yes). */
    public record CardAnswerRequest(String id, Integer answer) {
    }

    /** The careers ticked on the title card of one unit group; none ticked is a card that was shown and left alone. */
    public record TitleRequest(String unitGroup, List<String> careers) {
    }

    /**
     * {@code answers}: one choice (0 to 4) for each activity, in the order the screen showed them. {@code cards} and {@code titles}
     * are the second part of the check and may be absent. {@code pilot} is the box at the end of the check; it is read only while
     * the server's setting is on.
     */
    public record SaveRequest(List<Integer> answers, List<CardAnswerRequest> cards, List<TitleRequest> titles, Boolean pilot) {
    }

    /** {@code saved} false means a flat profile: nothing was saved and any earlier result is as it was. */
    public record SavedView(boolean saved, ResultView result) {
    }

    private static final int OUT_OF = InterestItems.PER_TYPE * 4;

    private final InterestItems instrument;
    private final InterestResults results;
    private final InterestCards cards;
    private final TaskCards taskCards;
    private final InterestCheckService check;
    private final InterestPilot pilot;
    private final String attribution;

    public InterestController(InterestItems instrument, InterestResults results, InterestAttribution attribution,
            InterestCards cards, TaskCards taskCards, InterestCheckService check, InterestPilot pilot) {
        this.instrument = instrument;
        this.results = results;
        this.cards = cards;
        this.taskCards = taskCards;
        this.check = check;
        this.pilot = pilot;
        this.attribution = attribution.text();
    }

    @GetMapping("/check")
    public CheckView check() {
        return new CheckView(instrument.instrument(), attribution, instrument.licenceUrl(), pilot.enabled(),
                instrument.items().stream().map(item -> new ItemView(item.position(), item.text())).toList(),
                instrument.answers().stream().map(answer -> new AnswerView(answer.score(), answer.label())).toList());
    }

    /** The caller's result, or 204 when they have none. */
    @GetMapping
    public ResponseEntity<ResultView> result(@AuthenticationPrincipal Jwt token) {
        long owner = ownerOf(token);
        return results.find(owner).map(found -> ResponseEntity.ok(view(found, tasksOf(owner))))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Scores the answers and keeps the six sums and the card answers in place of any earlier result. A flat profile saves nothing
     * (Decision 83(c)); an answer list that is not 30 choices of the five, a card the check does not offer, more than 8 task cards or
     * 2 title cards, an answer outside -1 to 1, and a tick of a career that is not in that card's unit group are refused, and
     * nothing changes.
     */
    @PutMapping
    public SavedView save(@AuthenticationPrincipal Jwt token, @RequestBody SaveRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer every one of the " + instrument.items().size() + " activities.");
        }
        List<InterestCheckService.CardAnswer> sentCards = request.cards() == null ? null
                : request.cards().stream().map(card -> card == null ? null : new InterestCheckService.CardAnswer(card.id(), card.answer())).toList();
        List<InterestCheckService.Title> sentTitles = request.titles() == null ? null
                : request.titles().stream().map(title -> title == null ? null : new InterestCheckService.Title(title.unitGroup(), title.careers())).toList();
        long owner = ownerOf(token);
        try {
            return check.save(owner, new InterestCheckService.Submission(request.answers(), sentCards, sentTitles,
                    Boolean.TRUE.equals(request.pilot())))
                    .map(saved -> new SavedView(true, view(saved, tasksOf(owner))))
                    .orElseGet(() -> new SavedView(false, null));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Deletes the caller's result and, with it, their card answers; 204 whether or not they had one. */
    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt token) {
        results.delete(ownerOf(token));
        return ResponseEntity.noContent().build();
    }

    private TasksView tasksOf(long owner) {
        List<TaskView> yes = new ArrayList<>();
        List<TaskView> no = new ArrayList<>();
        for (InterestCards.TaskAnswer answer : cards.tasks(owner)) {
            TaskCards.Card card = taskCards.byId(answer.cardId());
            if (card == null) {
                continue;
            }
            if (answer.answer() == 1) {
                yes.add(new TaskView(card.cardId(), card.text()));
            } else if (answer.answer() == -1) {
                no.add(new TaskView(card.cardId(), card.text()));
            }
        }
        return new TasksView(List.copyOf(yes), List.copyOf(no));
    }

    static ResultView view(InterestResults.Result result, TasksView tasks) {
        int[] scores = result.scores();
        InterestType[] types = InterestType.values();
        List<ScoreView> views = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            views.add(new ScoreView(String.valueOf(types[i].code()), types[i].label(), scores[i]));
        }
        return new ResultView(result.takenAt(), OUT_OF, List.copyOf(views), tasks);
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
