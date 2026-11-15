package com.careerguidance.backend.interest;

import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.InputScreen;
import com.careerguidance.backend.assistant.StudentContext;
import com.careerguidance.backend.conversation.BackgroundWork;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.picture.FieldStrands;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.picture.WorkKinds;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.recommendation.InterestQuestionModel;
import com.careerguidance.backend.recommendation.RecommendationService;

import tools.jackson.databind.json.JsonMapper;

/**
 * The interest check's parts (Decisions 83, 89, 95 and 102). The question bank, the unit groups' task lists and the occupations'
 * interest ratings are read once at start-up from the datasets folder, so a file that is missing or malformed stops the backend here
 * and not at a student's first press. The Mini-IP's items are no longer served (R-6); its saved results are still read.
 */
@Configuration
@EnableConfigurationProperties(InterestProperties.class)
class InterestConfig {

    @Bean
    OccupationInterests occupationInterests(KnowledgeBaseProperties datasets) {
        return OccupationInterests.load(datasets.datasetsDir());
    }

    @Bean
    UnitGroupTasks unitGroupTasks(KnowledgeBaseProperties datasets, JsonMapper json) {
        return UnitGroupTasks.load(datasets.datasetsDir(), json);
    }

    @Bean
    InterestResults interestResults(JdbcTemplate jdbc, Clock clock) {
        return new InterestResults(jdbc, clock);
    }

    @Bean
    InterestChecks interestChecks(JdbcTemplate jdbc, Clock clock, InterestResults results) {
        return new InterestChecks(jdbc, clock, results);
    }

    @Bean
    InterestFacets interestFacets(JdbcTemplate jdbc, Clock clock) {
        return new InterestFacets(jdbc, clock);
    }

    /** Decision 102(a): the job that labels facets with no direction and strength yet. */
    @Bean
    FacetLabels facetLabels(InterestFacets facets, InterestQuestionModel model, GenerationGuard guard, BackgroundWork background,
            InputScreen screen, ApplicationEventPublisher events) {
        return new FacetLabels(facets, model, guard, background, screen, events);
    }

    /** Decision 102, R-5 (item 6C.1): the platform's own question bank, checked against the kinds of work at start-up. */
    @Bean
    QuestionBank questionBank(KnowledgeBaseProperties datasets, JsonMapper json, WorkKinds kinds) {
        return QuestionBank.load(datasets.datasetsDir(), json, kinds);
    }

    /** Decision 146: the second layer's question bank, checked against the strands at start-up. */
    @Bean
    StrandBank strandBank(KnowledgeBaseProperties datasets, JsonMapper json, FieldStrands strands) {
        return StrandBank.load(datasets.datasetsDir(), json, strands);
    }

    @Bean
    CheckEngine checkEngine(WorkKinds kinds, QuestionBank bank, FieldStrands strands, StrandBank strandBank, InterestProperties properties) {
        return new CheckEngine(kinds, bank, strands, strandBank, properties.check().engine());
    }

    @Bean
    AdaptiveCheck adaptiveCheck(CheckEngine engine, CareerPictures careers, StudentPicture picture, RecommendationService recommendations,
            InputScreen screen, InterestQuestionModel model, GenerationGuard guard, InterestChecks checks, InterestFacets facets,
            MemoryStore memory, JdbcTemplate jdbc, InterestProperties properties, PlatformTransactionManager transactions,
            ObjectProvider<StudentContext> students, ProfileService profiles) {
        // Decision 152: the model's questions are written from what the student has told the platform (the student block the assistant
        // reads, at a larger budget, with their aspiration, what they bring and what they keep and the assistant remembers), taken when
        // a question is written so this bean does not wait on the assistant's
        CheckMaterial material = new CheckMaterial(students, profiles, facets, memory, picture);
        return new AdaptiveCheck(engine, careers, picture, recommendations::setAside, screen,
                new OwnWordsReader(model, guard, careers.kinds()),
                new QuestionWriter(model, guard, careers.kinds(), careers.strands(), properties.check().maxTokens()),
                material::of, checks, facets, memory, jdbc, new TransactionTemplate(transactions));
    }
}
