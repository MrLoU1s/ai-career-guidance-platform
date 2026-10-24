package com.careerguidance.backend.recommendation;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.careerguidance.backend.interest.InterestCheckService;
import com.careerguidance.backend.interest.InterestController;

/**
 * The second part of the interest check, student only (Decision 89(b), (d)): given the 30 answers and what the student has been asked
 * and has answered so far, the next card, a title card, or that the part is done. It reads no stored result and writes nothing, and it
 * logs nothing, so a student who leaves at any card leaves nothing behind. It takes no user from the request, and it needs none: what
 * it answers is a function of the body.
 */
@RestController
@RequestMapping("/api/interests/cards")
@PreAuthorize("hasRole('STUDENT')")
public class InterestCardsController {

    /**
     * {@code answers} are the 30 choices; {@code cards} the task cards answered so far, in the order they were shown; {@code titles} the
     * title cards shown so far with the careers ticked; {@code finish} that the student pressed Finish now.
     */
    public record CardsRequest(List<Integer> answers, List<InterestController.CardAnswerRequest> cards,
            List<InterestController.TitleRequest> titles, Boolean finish) {
    }

    private final InterestCardService service;

    public InterestCardsController(InterestCardService service) {
        this.service = service;
    }

    @PostMapping
    public InterestCardService.Next next(@RequestBody CardsRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer every one of the activities first.");
        }
        List<InterestCheckService.CardAnswer> cards = request.cards() == null ? null
                : request.cards().stream().map(card -> card == null ? null : new InterestCheckService.CardAnswer(card.id(), card.answer())).toList();
        List<InterestCheckService.Title> titles = request.titles() == null ? null
                : request.titles().stream().map(title -> title == null ? null : new InterestCheckService.Title(title.unitGroup(), title.careers())).toList();
        try {
            return service.next(request.answers(), cards, titles, Boolean.TRUE.equals(request.finish()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
