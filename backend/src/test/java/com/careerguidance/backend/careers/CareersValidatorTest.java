package com.careerguidance.backend.careers;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.careers.CareersValidator.Problem;
import com.careerguidance.backend.careers.CareersValidator.Report;

import tools.jackson.databind.json.JsonMapper;

/**
 * Decision 28's two implementations held to one set of planted faults (Decision 56, R2). The documentation
 * repository's {@code tools/validate_careers.py --dir datasets/fixtures/careers-invalid --expect-errors 30} reports
 * 30 errors and 0 warnings on this same folder (29 before Decision 98 added the look-alike rule); the run-time port must report exactly the same counts, and must
 * pass the real copy that the curation validator passes (0 errors, 0 warnings).
 */
class CareersValidatorTest {

    private static final Path FIXTURE = Path.of("../datasets/fixtures/careers-invalid");
    private static final Path REAL = Path.of("../datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static Report validate(Path dir) {
        return CareersValidator.validate(CareerRules.load(dir, JSON), CareersValidator.Copy.read(dir));
    }

    @Test
    void theSharedFixtureFailsWithTheSame30ErrorsTheCurationValidatorFinds() {
        Report report = validate(FIXTURE);

        assertThat(report.errors()).hasSize(30);
        assertThat(report.warnings()).isEmpty();
        // UC-07's alternate flow: every error names its record and its field.
        assertThat(report.errors()).allSatisfy(p -> {
            assertThat(p.record()).isNotBlank();
            assertThat(p.field()).isNotBlank();
        });
    }

    @Test
    void aFamilyWithAnExceptionInTheRulesMayHaveFewerCareersThanTheFloorWithoutAWarning() {
        // Decision 76: family 42 holds one career (Travel Agent) by Muiyuro's choice; the exception is read from the rule file
        // and the real copy, which has that one career, reports no warning. The fixture, which has none, is unaffected.
        assertThat(CareerRules.load(REAL, JSON).floorExceptions()).containsExactly("42");
        assertThat(CareerRules.load(FIXTURE, JSON).floorExceptions()).isEmpty();
        assertThat(validate(REAL).warnings()).isEmpty();
    }

    @Test
    void eachKindOfPlantedFaultIsAmongThem() {
        List<String> found = validate(FIXTURE).errors().stream().map(Problem::toString).toList();

        assertThat(found).anyMatch(e -> e.contains("(BADID)") && e.contains("does not match"));
        assertThat(found).anyMatch(e -> e.contains("(C901)") && e.contains("duplicate career_id"));
        assertThat(found).anyMatch(e -> e.contains("(C903)") && e.contains("cap is 60"));
        assertThat(found).anyMatch(e -> e.contains("(C904)") && e.contains("was typed"));
        assertThat(found).anyMatch(e -> e.contains("(C904)") && e.contains("not in the discipline vocabulary"));
        assertThat(found).anyMatch(e -> e.contains("(C905)") && e.contains("url wording"));
        assertThat(found).anyMatch(e -> e.contains("(C905)") && e.contains("pay wording"));
        assertThat(found).anyMatch(e -> e.contains("(C905)") && e.contains("no year"));
        assertThat(found).anyMatch(e -> e.contains("(C905)") && e.contains("route_exam is true but"));
        assertThat(found).anyMatch(e -> e.contains("(C903)") && e.contains("route_exam is false but"));
        assertThat(found).anyMatch(e -> e.contains("(C904)") && e.contains("route_internship 'maybe'"));
        assertThat(found).anyMatch(e -> e.contains("a locator is required"));
        assertThat(found).anyMatch(e -> e.contains("FIXTURE-MISSING"));
        assertThat(found).anyMatch(e -> e.startsWith("BADID") && e.contains("no provenance row"));
        assertThat(found).anyMatch(e -> e.startsWith("C904") && e.contains("a false flag cites nothing"));
        assertThat(found).anyMatch(e -> e.contains("licence_terms_quoted is empty"));
        assertThat(found).anyMatch(e -> e.contains("attribution_text is empty"));
        assertThat(found).anyMatch(e -> e.contains("family '77' is not covered"));
        assertThat(found).anyMatch(e -> e.contains("mapped to no family"));
        assertThat(found).anyMatch(e -> e.contains("basis 'guess'"));
        // Decision 98, D4: two active careers of the fixture share one description
        assertThat(found).anyMatch(e -> e.contains("share one description"));
    }

    @Test
    void theRealCopyPassesWithNoErrorAndNoWarning() {
        Report report = validate(REAL);

        assertThat(report.errors()).isEmpty();
        assertThat(report.warnings()).isEmpty();
    }
}
