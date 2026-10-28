package com.careerguidance.backend.assistant;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.knowledge.DocumentRegister;
import com.careerguidance.backend.recommendation.RecommenderRules;

/**
 * One active career's recorded facts, as the careers dataset holds them (items A1b and A1c). The fields are the ones FR-04's
 * card shows plus the related fields of study; the text is the dataset's own and is not reworded. The profile document that
 * says the same in prose is named as the source, so a card points to a document the student can read.
 */
@Component
public class CareerFacts {

    private final JdbcTemplate jdbc;
    private final DocumentRegister register;
    private final RecommenderRules rules;

    public CareerFacts(JdbcTemplate jdbc, DocumentRegister register, RecommenderRules rules) {
        this.jdbc = jdbc;
        this.register = register;
        this.rules = rules;
    }

    /** The career's facts, or empty if it is not an active career. */
    public Optional<Map<String, Object>> of(String careerId) {
        List<Map<String, Object>> found = jdbc.queryForList("SELECT career_id, title, industry, description, "
                + "required_skills, related_fields, entry_routes, knowledge, tools, activities FROM career_records WHERE career_id = ? "
                + "AND status = 'active'", careerId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> row = found.get(0);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("careerId", row.get("career_id"));
        facts.put("title", row.get("title"));
        facts.put("industry", row.get("industry"));
        facts.put("description", row.get("description"));
        facts.put("requiredSkills", split((String) row.get("required_skills")));
        facts.put("relatedFields", split((String) row.get("related_fields")));
        facts.put("entryRoutes", row.get("entry_routes"));
        // Decision 98, D2: what the work draws on and involves, from the career's O*NET occupation
        facts.put("knowledgeAreas", split((String) row.get("knowledge")));
        facts.put("toolsAndTechnology", split((String) row.get("tools")));
        facts.put("workActivities", split((String) row.get("activities")));
        String document = "profile-" + careerId.toLowerCase(Locale.ROOT);
        String title = register.title(document);
        if (title != null) {
            facts.put("source", Map.of("documentId", document, "title", title));
        }
        return Optional.of(facts);
    }

    private List<String> split(String value) {
        return Arrays.stream(value.split(Pattern.quote(rules.skillSeparator()), -1)).map(String::strip)
                .filter(s -> !s.isEmpty()).toList();
    }
}
