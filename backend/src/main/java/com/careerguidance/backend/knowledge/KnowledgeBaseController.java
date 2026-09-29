package com.careerguidance.backend.knowledge;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The source credits every "Retrieved from:" line links to (FR-03 output; Decision 48(f)). Any signed-in user. */
@RestController
@RequestMapping("/api/knowledge-base")
public class KnowledgeBaseController {

    private final SourceCredits credits;

    public KnowledgeBaseController(SourceCredits credits) {
        this.credits = credits;
    }

    @GetMapping("/credits")
    public List<SourceCredits.Credit> credits() {
        return credits.all();
    }
}
