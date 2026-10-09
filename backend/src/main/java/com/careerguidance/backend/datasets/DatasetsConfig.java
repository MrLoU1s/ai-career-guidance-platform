package com.careerguidance.backend.datasets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.KnowledgeBaseProperties;
import com.careerguidance.backend.recommendation.CareerRanking;

import tools.jackson.databind.json.JsonMapper;

@Configuration
class DatasetsConfig {

    private static final Logger log = LoggerFactory.getLogger(DatasetsConfig.class);

    @Bean
    DatasetImportService datasetImportService(KnowledgeBaseProperties properties, JsonMapper json, JdbcTemplate jdbc,
            PlatformTransactionManager transactions, CareersImporter careers, KnowledgeBaseImporter knowledge,
            CareerRanking ranking) {
        return new DatasetImportService(properties.datasetsDir(), json, jdbc, new TransactionTemplate(transactions),
                careers, knowledge, ranking);
    }

    /**
     * Brings the careers and the knowledge base up to the repository copy at startup, as the administrator's import
     * does (Part 2, rule 9), then makes sure the recommender holds the loaded careers (G-a E1). Either step may fail
     * without stopping the backend, since sign-in, profiles and chat do not depend on them: a refused or failed
     * import leaves everything as it was and says why in the log, by identifier and message only, and a recommender
     * that is not refreshed now is refreshed by the first ranking that finds it stale (R3).
     */
    @Bean
    @ConditionalOnBooleanProperty("app.datasets.import-on-startup")
    ApplicationRunner datasetsImportOnStartup(DatasetImportService datasets, CareerRanking ranking) {
        return args -> {
            DatasetReport report = null;
            try {
                report = datasets.importCopy();
                report.errors().forEach(problem -> log.error("Dataset import refused: {} {} / {}: {}", problem.part(),
                        problem.record(), problem.field(), problem.message()));
            } catch (RuntimeException e) {
                log.error("Dataset import failed; nothing was changed: {}", e.getMessage());
            }
            if (report == null || !Boolean.TRUE.equals(report.recommenderRefreshed())) {
                try {
                    ranking.refresh();
                } catch (RuntimeException e) {
                    log.warn("Recommender not refreshed at startup; the first ranking will retry: {}", e.getMessage());
                }
            }
        };
    }
}
