package com.careerguidance.backend.careers;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The active careers a student may choose a review against (G-b point 3: "an active career, the same selector as G-c";
 * Decision 58, R6, promoted). Identifiers and titles only, by title: nothing a student chooses is stored here, and a
 * retired career is not offered. Sprint 4's interview selector reads the same list (G-c point 1).
 */
@RestController
@RequestMapping("/api/careers")
@PreAuthorize("hasRole('STUDENT')")
public class CareerListController {

    public record CareerOption(String careerId, String title) {
    }

    private final JdbcTemplate jdbc;

    public CareerListController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<CareerOption> active() {
        return jdbc.query("SELECT career_id, title FROM career_records WHERE status = 'active' ORDER BY title, career_id",
                (rs, row) -> new CareerOption(rs.getString("career_id"), rs.getString("title")));
    }
}
