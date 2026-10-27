package com.careerguidance.backend.recommendation;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The second part of the interest check, student only (Decision 95(a)): given the 30 answers and the questions asked so far with the
 * student's answers, the next question written by the model, or the facets to say back. It reads no stored result and writes nothing,
 * so a student who leaves at any question leaves nothing behind. The student is the token's subject, used only to charge the model
 * call to them and to read their profile for the prompt; nothing in the request names a student.
 */
@RestController
@RequestMapping("/api/interests/questions")
@PreAuthorize("hasRole('STUDENT')")
public class InterestQuestionsController {

    /** One question the student was asked, sent back with their answer: a choice's position (from 0) or their own words, or both. */
    public record AskedRequest(String question, List<String> choices, Integer choice, String ownWords) {
    }

    /** {@code answers} are the 30 choices; {@code asked} the questions so far, in order; {@code finish} that Finish now was pressed. */
    public record QuestionsRequest(List<Integer> answers, List<AskedRequest> asked, Boolean finish) {
    }

    private final InterestQuestions questions;

    public InterestQuestionsController(InterestQuestions questions) {
        this.questions = questions;
    }

    @PostMapping
    public InterestQuestions.Step next(@AuthenticationPrincipal Jwt token, @RequestBody QuestionsRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer every one of the activities first.");
        }
        List<InterestQuestions.Asked> asked = request.asked() == null ? null : request.asked().stream()
                .map(one -> one == null ? null : new InterestQuestions.Asked(one.question(), one.choices(), one.choice(), one.ownWords()))
                .toList();
        try {
            return questions.next(Long.parseLong(token.getSubject()), request.answers(), asked, Boolean.TRUE.equals(request.finish()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
