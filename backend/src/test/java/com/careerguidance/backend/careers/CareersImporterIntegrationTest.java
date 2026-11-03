package com.careerguidance.backend.careers;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.careers.CareersImporter.Outcome;
import com.careerguidance.backend.careers.CareersImporter.Result;
import com.careerguidance.backend.knowledge.Csv;

/**
 * FR-07's acceptance tests 1 to 5, 7 and 8 ({@code recommender-sprint-specification.md} Part 2), against the
 * deployment's own database image, over the real copy, the shared planted-fault fixture, and altered temporary
 * copies of the real one. "Nothing changed" is a comparison of a fingerprint of the whole table, never an
 * assumption.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class CareersImporterIntegrationTest {

    private static final Path REAL = Path.of("../datasets");

    /** What the real copy holds, read from it, so growing the datasets (Decision 68) changes no test. */
    private static final String DATASET_VERSION = versionOf("dataset_version");
    private static final int CAREERS = activeCareers();

    private static String versionOf(String key) {
        try {
            return com.jayway.jsonpath.JsonPath.read(Files.readString(REAL.resolve("curation-rules.json")), "$." + key);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int activeCareers() {
        try {
            return (int) Csv.read(Files.readString(REAL.resolve("careers.csv"))).stream()
                    .filter(row -> "active".equals(row.get("status"))).count();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
    private static final Path FIXTURE = Path.of("../datasets/fixtures/careers-invalid");

    @Autowired
    private CareersImporter importer;

    @Autowired
    private JdbcTemplate jdbc;

    @TempDir
    private Path temp;

    @BeforeEach
    void emptyTables() {
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        // Only this class's own student: the administrator and other classes' accounts share the Spring context.
        jdbc.update("DELETE FROM users WHERE email = 'retire.test@strathmore.edu'");
    }

    private String fingerprint() {
        return jdbc.queryForObject("SELECT count(*) || ':' || coalesce(md5(string_agg(t::text, '|' ORDER BY "
                + "career_id)), '') FROM career_records t", String.class);
    }

    /** A temporary copy of the real datasets folder: the files the careers import reads, and nothing else. */
    private Path copyOfReal() throws IOException {
        for (String name : List.of("curation-rules.json", "careers.csv", "provenance.csv", "sources.csv", "occupation-extras.csv",
                "career-pictures.csv", "work-kinds.json")) {
            Files.copy(REAL.resolve(name), temp.resolve(name));
        }
        Path docs = Files.createDirectories(temp.resolve("knowledge-base/documents"));
        Files.copy(REAL.resolve("knowledge-base/documents.csv"), temp.resolve("knowledge-base/documents.csv"));
        try (Stream<Path> files = Files.list(REAL.resolve("knowledge-base/documents"))) {
            for (Path file : files.toList()) {
                Files.copy(file, docs.resolve(file.getFileName()));
            }
        }
        return temp;
    }

    private static void replaceOnce(Path file, String from, String to) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertThat(text.split(java.util.regex.Pattern.quote(from), -1)).as("occurrences of %s in %s", from, file)
                .hasSize(2);
        Files.writeString(file, text.replace(from, to), StandardCharsets.UTF_8);
    }

    private static void dropLine(Path file, String startingWith) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<String> kept = lines.stream().filter(l -> !l.startsWith(startingWith)).toList();
        assertThat(kept).hasSize(lines.size() - 1);
        Files.write(file, kept, StandardCharsets.UTF_8);
    }

    // ===== test 1: the real copy loads ===================================================================

    @Test
    void theRealCopyLoadsEveryCareerWithItsVersion() throws IOException {
        Result result = importer.importCopy();

        assertThat(result.outcome()).isEqualTo(Outcome.APPLIED);
        assertThat(result.versionBefore()).isNull();
        assertThat(result.versionAfter()).isEqualTo(DATASET_VERSION);
        assertThat(result.active()).isEqualTo(CAREERS);
        assertThat(result.retired()).isZero();
        assertThat(result.added()).hasSize(CAREERS);
        assertThat(jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class))
                .containsExactly(DATASET_VERSION);

        // Every field is stored exactly as the file holds it: the recommender encodes these very strings.
        List<Map<String, String>> rows = Csv.read(Files.readString(REAL.resolve("careers.csv")));
        for (Map<String, String> row : rows) {
            Map<String, Object> stored = jdbc.queryForMap("SELECT * FROM career_records WHERE career_id = ?",
                    row.get("career_id"));
            for (String field : List.of("kesco_code", "title", "description", "required_skills", "related_fields",
                    "industry", "entry_routes", "status")) {
                assertThat(stored.get(field)).as("%s.%s", row.get("career_id"), field).isEqualTo(row.get(field));
            }
            assertThat(stored.get("route_internship")).isEqualTo(Boolean.parseBoolean(row.get("route_internship")));
            assertThat(stored.get("route_exam")).isEqualTo(Boolean.parseBoolean(row.get("route_exam")));
        }
    }

    // ===== test 2: the shared fixture, and nothing changes ===============================================

    @Test
    void theSharedFixtureIsRefusedWith29ErrorsAndChangesNothing() {
        importer.importCopy();
        String before = fingerprint();

        Result result = importer.importFrom(FIXTURE);

        assertThat(result.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(result.errors()).hasSize(30);
        assertThat(result.errors()).allSatisfy(p -> assertThat(p.field()).isNotBlank());
        assertThat(result.versionAfter()).isEqualTo(DATASET_VERSION);
        assertThat(fingerprint()).isEqualTo(before);
    }

    @Test
    void aBadCopyIntoAnEmptyTableLeavesItEmpty() {
        assertThat(importer.importFrom(FIXTURE).outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isZero();
    }

    // ===== test 3: retire, never delete ==================================================================

    @Test
    void aCopyThatOmitsALoadedCareerIsRefused() {
        // Every covered family holds exactly three careers, so a copy that drops one fails the coverage rule before
        // this rule is reached. The same situation, seen from the other side: a career is loaded that the copy lacks.
        importer.importCopy();
        jdbc.update("INSERT INTO career_records SELECT 'C999', kesco_code, title, description, required_skills, "
                + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version "
                + "FROM career_records WHERE career_id = 'C001'");
        String before = fingerprint();

        Result result = importer.importCopy();

        assertThat(result.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(result.errors()).singleElement().satisfies(p -> {
            assertThat(p.record()).isEqualTo("C999");
            assertThat(p.message()).contains("retired");
        });
        assertThat(fingerprint()).isEqualTo(before);
    }

    // ===== test 4: a change of content needs a change of version ==========================================

    @Test
    void changedContentUnderTheLoadedVersionIsRefused() throws IOException {
        importer.importCopy();
        String before = fingerprint();
        Path copy = copyOfReal();
        replaceOnce(copy.resolve("careers.csv"), "C001,2512-12,Software Engineer,", "C001,2512-12,Software Engineers,");

        Result result = importer.importFrom(copy);

        assertThat(result.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(result.errors()).singleElement()
                .satisfies(p -> assertThat(p.field()).isEqualTo("dataset_version"));
        assertThat(fingerprint()).isEqualTo(before);
    }

    // ===== test 5: retiring keeps the row, and what refers to it =========================================

    @Test
    void retiringACareerKeepsItsRowAndTheRecommendationsThatNameIt() throws IOException {
        importer.importCopy();
        jdbc.update("INSERT INTO users (email, role) VALUES ('retire.test@strathmore.edu', 'STUDENT')");
        Long profile = jdbc.queryForObject("INSERT INTO student_profiles (user_id) SELECT user_id FROM users "
                + "WHERE email = 'retire.test@strathmore.edu' RETURNING student_profile_id", Long.class);
        Long recommendation = jdbc.queryForObject("INSERT INTO recommendations (student_profile_id, created_at, "
                + "dataset_version, ranking_config) VALUES (?, now(), '" + DATASET_VERSION + "', '{}') RETURNING recommendation_id",
                Long.class, profile);
        jdbc.update("INSERT INTO recommendation_items VALUES (?, 'C017', 1, 0.5)", recommendation);

        Path copy = copyOfReal();
        String row = Files.readAllLines(copy.resolve("careers.csv")).stream().filter(l -> l.startsWith("C017,"))
                .findFirst().orElseThrow();
        replaceOnce(copy.resolve("careers.csv"), row, row.substring(0, row.lastIndexOf(',')) + ",retired");
        replaceOnce(copy.resolve("curation-rules.json"), "\"dataset_version\": \"" + DATASET_VERSION + "\"",
                "\"dataset_version\": \"0.2.1-test\"");
        // Curation would regenerate the profiles for the new version and drop the retired career's (validate_kb.py).
        dropLine(copy.resolve("knowledge-base/documents.csv"), "profile-c017,");
        Files.delete(copy.resolve("knowledge-base/documents/profile-c017.md"));
        try (Stream<Path> docs = Files.list(copy.resolve("knowledge-base/documents"))) {
            for (Path doc : docs.filter(d -> d.getFileName().toString().startsWith("profile-")).toList()) {
                Files.writeString(doc, Files.readString(doc).replace("dataset version " + DATASET_VERSION,
                        "dataset version 0.2.1-test"));
            }
        }

        Result result = importer.importFrom(copy);

        assertThat(result.errors()).isEmpty();
        assertThat(result.outcome()).isEqualTo(Outcome.APPLIED);
        assertThat(result.retiredNow()).containsExactly("C017");
        assertThat(result.updated()).containsOnlyKeys("C017");
        assertThat(result.active()).isEqualTo(CAREERS - 1);
        assertThat(result.retired()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM career_records WHERE career_id = 'C017'", String.class))
                .isEqualTo("retired");
        assertThat(jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class))
                .containsExactly("0.2.1-test");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_items WHERE career_id = 'C017'",
                Integer.class)).isEqualTo(1);
    }

    // ===== test 7: an unchanged copy changes nothing =====================================================

    @Test
    void reImportingTheSameCopyReportsNoChange() {
        importer.importCopy();
        String before = fingerprint();

        Result result = importer.importCopy();

        assertThat(result.outcome()).isEqualTo(Outcome.NO_CHANGE);
        assertThat(result.added()).isEmpty();
        assertThat(result.updated()).isEmpty();
        assertThat(fingerprint()).isEqualTo(before);
    }

    // ===== test 8: career profiles follow the careers ====================================================

    @Test
    void anActiveCareerWithoutItsProfileDocumentIsRefused() throws IOException {
        Path copy = copyOfReal();
        dropLine(copy.resolve("knowledge-base/documents.csv"), "profile-c001,");

        Result result = importer.importFrom(copy);

        assertThat(result.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(result.errors()).singleElement().satisfies(p -> assertThat(p.record()).isEqualTo("C001"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isZero();
    }

    @Test
    void aProfileGeneratedFromAnotherDatasetVersionIsRefused() throws IOException {
        Path copy = copyOfReal();
        replaceOnce(copy.resolve("knowledge-base/documents/profile-c010.md"),
                "(dataset version " + DATASET_VERSION + "). It states", "(dataset version 0.1.0). It states");
        replaceOnce(copy.resolve("knowledge-base/documents/profile-c010.md"),
                "(dataset version " + DATASET_VERSION + "). Skills", "(dataset version 0.1.0). Skills");

        Result result = importer.importFrom(copy);

        assertThat(result.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(result.errors()).singleElement().satisfies(p -> assertThat(p.message()).contains("profile-c010"));
    }

    @Test
    void aProfileForARetiredCareerIsRefused() throws IOException {
        Path copy = copyOfReal();
        String row = Files.readAllLines(copy.resolve("careers.csv")).stream().filter(l -> l.startsWith("C017,"))
                .findFirst().orElseThrow();
        replaceOnce(copy.resolve("careers.csv"), row, row.substring(0, row.lastIndexOf(',')) + ",retired");

        Result result = importer.importFrom(copy);

        assertThat(result.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(result.errors()).singleElement().satisfies(p -> assertThat(p.record()).isEqualTo("profile-c017"));
    }
}
