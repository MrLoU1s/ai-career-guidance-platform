package com.careerguidance.backend.picture;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.InputScreen;
import com.careerguidance.backend.conversation.BackgroundWork;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.recommendation.InterestQuestionModel;
import com.careerguidance.backend.recommendation.RankingV2Rules;

import tools.jackson.databind.json.JsonMapper;

/**
 * The pictures (Decision 102; v2 plan 6.20, Sprint 6B). The kinds of work are read once at start-up from the datasets folder, so a
 * missing or malformed file stops the backend here and not at a student's first press.
 */
@Configuration
class PictureConfig {

    @Bean
    WorkKinds workKinds(KnowledgeBaseProperties datasets, JsonMapper json) {
        return WorkKinds.load(datasets.datasetsDir(), json);
    }

    /** Decision 146: the fields and their strands, read with the kinds; a file out of step with itself stops the backend here. */
    @Bean
    FieldStrands fieldStrands(KnowledgeBaseProperties datasets, JsonMapper json) {
        return FieldStrands.load(datasets.datasetsDir(), json);
    }

    @Bean
    CareerPictures careerPictures(JdbcTemplate jdbc, WorkKinds kinds, FieldStrands strands) {
        return new CareerPictures(jdbc, kinds, strands);
    }

    @Bean
    StudentPicture studentPicture(JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock,
            StudentProfileRepository profiles, InterestFacets facets, MemoryStore memory, InterestResults results,
            CareerPictures careers) {
        return new StudentPicture(jdbc, new TransactionTemplate(transactions), clock, profiles, facets, memory, results, careers);
    }

    @Bean
    PictureReader pictureReader(StudentPicture picture, InterestQuestionModel model, GenerationGuard guard, BackgroundWork background,
            InputScreen screen, JdbcTemplate jdbc, RankingV2Rules rules) {
        Map<String, String> constraints = new LinkedHashMap<>();
        rules.constraintNotes().forEach(rule -> constraints.put(rule.id(), rule.about()));
        return new PictureReader(picture, model, guard, background, screen, jdbc, constraints);
    }
}
