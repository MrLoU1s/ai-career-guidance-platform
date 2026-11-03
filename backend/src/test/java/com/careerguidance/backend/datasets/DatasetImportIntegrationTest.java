package com.careerguidance.backend.datasets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.recommendation.RecommenderClient;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * FR-07 and FR-08 as the administrator runs them (specification Part 2, acceptance tests 6 and 9 to 15): the careers and
 * the knowledge base imported from the repository copy as one unit, all or nothing, through the real security chain
 * and a real PostgreSQL. The model server and the recommender are stood in for ({@link FakeEncoder},
 * {@link FakeRecommender}): no test needs Ollama. Every "nothing changed" is a comparison of a fingerprint of both
 * tables taken before and after, never an assumption. Altered copies are made from the real datasets in a temporary
 * folder.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, DatasetImportIntegrationTest.Fakes.class})
class DatasetImportIntegrationTest {

    private static final Path REAL = Path.of("../datasets");

    /** What the real copy holds, read from it, so growing the datasets (Decision 68) changes no test. */
    private static final String DATASET_VERSION = versionOf("dataset_version");
    private static final int CAREERS = activeCareers();

    private static String versionOf(String key) {
        try {
            return JsonPath.read(Files.readString(REAL.resolve("curation-rules.json")), "$." + key);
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
    private static final int DOCUMENTS = documentCount();

    private static int documentCount() {
        try {
            return Csv.read(Files.readString(REAL.resolve("knowledge-base/documents.csv"))).size();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
    private static final Path FIXTURE = Path.of("../datasets/fixtures/careers-invalid");
    private static final String ADMIN_EMAIL = "admin@test.local";
    private static final String ADMIN_PASSWORD = "Test-Fixture-Value-7!";

    /** Embeds without a model: a unit vector from the text, so equal texts embed equally. Counts what it is asked. */
    static class FakeEncoder implements EmbeddingClient {

        final AtomicInteger texts = new AtomicInteger();
        final AtomicInteger batches = new AtomicInteger();
        volatile int failAfterBatches = -1;
        volatile CountDownLatch entered;
        volatile CountDownLatch release;

        void reset() {
            texts.set(0);
            batches.set(0);
            failAfterBatches = -1;
            entered = null;
            release = null;
        }

        @Override
        public List<float[]> embed(List<String> input) {
            CountDownLatch inside = entered;
            if (inside != null) {
                inside.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (failAfterBatches >= 0 && batches.incrementAndGet() > failAfterBatches) {
                throw new ModelUnavailableException("the stand-in encoder was told to fail");
            }
            texts.addAndGet(input.size());
            List<float[]> vectors = new ArrayList<>();
            for (String text : input) {
                Random random = new Random(text.hashCode());
                float[] v = new float[768];
                double norm = 0;
                for (int i = 0; i < v.length; i++) {
                    v[i] = (float) random.nextGaussian();
                    norm += v[i] * v[i];
                }
                for (int i = 0; i < v.length; i++) {
                    v[i] /= (float) Math.sqrt(norm);
                }
                vectors.add(v);
            }
            return vectors;
        }
    }

    /** Holds what it was refreshed with, as the real recommender does. */
    static class FakeRecommender implements RecommenderClient {

        String heldVersion;
        List<String> heldIds = new ArrayList<>();
        int refreshes;
        RuntimeException refreshFailure;

        void reset() {
            heldVersion = null;
            heldIds = new ArrayList<>();
            refreshes = 0;
            refreshFailure = null;
        }

        @Override
        public void refresh(RefreshRequest request) {
            if (refreshFailure != null) {
                throw refreshFailure;
            }
            refreshes++;
            heldVersion = request.datasetVersion();
            heldIds = request.careers().stream().map(CareerText::careerId).toList();
        }

        @Override
        public List<Ranked> rank(RankRequest request) {
            throw new UnsupportedOperationException("not used by an import");
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @Primary
        FakeEncoder fakeEncoder() {
            return new FakeEncoder();
        }

        @Bean
        @Primary
        FakeRecommender fakeRecommender() {
            return new FakeRecommender();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DatasetImportService service;

    @Autowired
    private FakeEncoder encoder;

    @Autowired
    private FakeRecommender recommender;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AdministratorBootstrap bootstrap;

    @TempDir
    private Path temp;

    @BeforeEach
    void emptyDeployment() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        bootstrap.run(null);
        encoder.reset();
        recommender.reset();
    }

    // ===== what is loaded, and what the repository holds =======================================================

    @Test
    void theStatusShowsWhatIsLoadedBesideTheVersionsTheRepositoryHolds() throws Exception {
        String empty = asAdmin(get("/api/admin/datasets")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(JsonPath.<Map<String, Object>>read(empty, "$").keySet()).containsExactlyInAnyOrder("careers", "knowledgeBase");
        assertThat(JsonPath.<Map<String, Object>>read(empty, "$.careers").keySet())
                .containsExactlyInAnyOrder("loadedVersion", "active", "retired", "repositoryVersion");
        assertThat(JsonPath.<Map<String, Object>>read(empty, "$.knowledgeBase").keySet())
                .containsExactlyInAnyOrder("loadedVersion", "documents", "passages", "repositoryVersion");
        assertThat(JsonPath.<Object>read(empty, "$.careers.loadedVersion")).isNull();
        assertThat(JsonPath.<Integer>read(empty, "$.careers.active")).isZero();
        assertThat(JsonPath.<String>read(empty, "$.careers.repositoryVersion")).isEqualTo(repositoryVersion("dataset_version"));
        assertThat(JsonPath.<Object>read(empty, "$.knowledgeBase.loadedVersion")).isNull();
        assertThat(JsonPath.<Integer>read(empty, "$.knowledgeBase.passages")).isZero();

        asAdmin(post("/api/admin/datasets/import")).andExpect(status().isOk());

        asAdmin(get("/api/admin/datasets")).andExpect(status().isOk())
                .andExpect(jsonPath("$.careers.loadedVersion").value(DATASET_VERSION))
                .andExpect(jsonPath("$.careers.active").value(CAREERS))
                .andExpect(jsonPath("$.careers.retired").value(0))
                .andExpect(jsonPath("$.careers.repositoryVersion").value(DATASET_VERSION))
                .andExpect(jsonPath("$.knowledgeBase.loadedVersion").value(repositoryVersionOfKnowledgeBase()))
                .andExpect(jsonPath("$.knowledgeBase.documents").value(DOCUMENTS))
                .andExpect(jsonPath("$.knowledgeBase.passages").value(org.hamcrest.Matchers.greaterThan(DOCUMENTS)))
                .andExpect(jsonPath("$.knowledgeBase.repositoryVersion").value(repositoryVersionOfKnowledgeBase()));
    }

    // ===== a good copy ===========================================================================================

    @Test
    void aFreshDeploymentLoadsBothHalvesAsOneApplicationAndTheRecommenderIsGivenTheCareers() throws Exception {
        String body = asAdmin(post("/api/admin/datasets/import")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(JsonPath.<Map<String, Object>>read(body, "$").keySet()).containsExactlyInAnyOrder("outcome",
                "careers", "knowledgeBase", "errors", "warnings", "recommenderRefreshed");
        assertThat(JsonPath.<String>read(body, "$.outcome")).isEqualTo("APPLIED");
        assertThat(JsonPath.<Object>read(body, "$.careers.versionBefore")).isNull();
        assertThat(JsonPath.<String>read(body, "$.careers.versionAfter")).isEqualTo(DATASET_VERSION);
        assertThat(JsonPath.<Integer>read(body, "$.careers.active")).isEqualTo(CAREERS);
        assertThat(JsonPath.<List<String>>read(body, "$.careers.added")).hasSize(CAREERS).contains("C001", com.careerguidance.backend.RealDatasets.LAST_CAREER_ID);
        assertThat(JsonPath.<Object>read(body, "$.knowledgeBase.versionBefore")).isNull();
        assertThat(JsonPath.<String>read(body, "$.knowledgeBase.versionAfter")).isEqualTo(repositoryVersionOfKnowledgeBase());
        assertThat(JsonPath.<Integer>read(body, "$.knowledgeBase.documents")).isEqualTo(DOCUMENTS);
        assertThat(JsonPath.<Integer>read(body, "$.knowledgeBase.passages")).isGreaterThan(DOCUMENTS);
        assertThat(JsonPath.<List<String>>read(body, "$.knowledgeBase.documentsAdded")).hasSize(DOCUMENTS);
        assertThat(JsonPath.<Boolean>read(body, "$.recommenderRefreshed")).isTrue();
        assertThat(JsonPath.<List<?>>read(body, "$.errors")).isEmpty();

        // The effect, by query (gotcha T24): both tables hold the copy, and the recommender holds the careers.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'active'", Integer.class)).isEqualTo(CAREERS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isEqualTo(JsonPath.<Integer>read(body, "$.knowledgeBase.passages"));
        assertThat(recommender.heldVersion).isEqualTo(DATASET_VERSION);
        assertThat(recommender.heldIds).hasSize(CAREERS);

        // FR-07 output: identifiers and field names, never a field's own text.
        assertThat(body).doesNotContain("Advises clients").doesNotContain("Formal legal education")
                .doesNotContain("Practising requires registration");
    }

    @Test
    void reImportingTheSameCopyReportsNoChangeAndWritesAndEmbedsNothing() throws Exception {
        service.importCopy();
        String before = fingerprint();
        int embedded = encoder.texts.get();
        int refreshes = recommender.refreshes;

        String body = asAdmin(post("/api/admin/datasets/import")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(JsonPath.<String>read(body, "$.outcome")).isEqualTo("NO_CHANGE");
        assertThat(JsonPath.<Integer>read(body, "$.careers.active")).isEqualTo(CAREERS);
        assertThat(JsonPath.<Integer>read(body, "$.knowledgeBase.passages")).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class));
        assertThat(JsonPath.<List<?>>read(body, "$.careers.added")).isEmpty();
        assertThat(JsonPath.<Object>read(body, "$.recommenderRefreshed")).isNull();
        assertThat(fingerprint()).isEqualTo(before);
        assertThat(encoder.texts.get()).isEqualTo(embedded);
        assertThat(recommender.refreshes).isEqualTo(refreshes);
    }

    @Test
    void aRecommenderThatCannotBeRefreshedDoesNotUndoAValidImport() throws Exception {
        recommender.refreshFailure = new RecommenderClient.UnavailableException("encoder unavailable");

        String body = asAdmin(post("/api/admin/datasets/import")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(JsonPath.<String>read(body, "$.outcome")).isEqualTo("APPLIED");
        assertThat(JsonPath.<Boolean>read(body, "$.recommenderRefreshed")).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isEqualTo(CAREERS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isGreaterThan(DOCUMENTS);
    }

    // ===== careers and knowledge base change together (FR-07 output) ==========================================

    @Test
    void retiringACareerRetiresItsProfileDocumentInTheSameImportAndTheRecommenderLosesIt() throws IOException {
        service.importCopy();
        Path copy = copyOfDatasets();
        retireC017(copy);

        DatasetReport report = service.importFrom(copy);

        assertThat(report.errors()).isEmpty();
        assertThat(report.outcome()).isEqualTo(DatasetReport.Outcome.APPLIED);
        assertThat(report.careers().versionAfter()).isEqualTo("0.2.1-test");
        assertThat(report.careers().retiredNow()).containsExactly("C017");
        assertThat(report.careers().active()).isEqualTo(CAREERS - 1);
        assertThat(report.careers().retired()).isEqualTo(1);
        assertThat(report.knowledgeBase().versionAfter()).isEqualTo("0.3.4-test");
        assertThat(report.knowledgeBase().documentsRemoved()).containsExactly("profile-c017");
        // The dataset version is written in a profile's "Scope" line and its footer, neither of which the chunker
        // indexes, so no remaining profile's passages change: only the retired career's document goes.
        assertThat(report.knowledgeBase().documentsChanged()).isEmpty();
        assertThat(report.recommenderRefreshed()).isTrue();
        assertThat(recommender.heldIds).hasSize(CAREERS - 1).doesNotContain("C017");
        assertThat(recommender.heldVersion).isEqualTo("0.2.1-test");
        assertThat(jdbc.queryForObject("SELECT status FROM career_records WHERE career_id = 'C017'", String.class)).isEqualTo("retired");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages WHERE document_id = 'profile-c017'", Integer.class)).isZero();
    }

    // ===== FR-08 tests 9 and 10: documents added and removed ===================================================

    @Test
    void addingADocumentAddsItsPassages() throws IOException {
        service.importCopy();
        int baseline = jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class);
        Path copy = copyOfDatasets();
        addDocument(copy, "extra-test-document");
        bumpKnowledgeBaseVersion(copy, "0.3.4-test");

        DatasetReport report = service.importFrom(copy);

        assertThat(report.errors()).isEmpty();
        assertThat(report.outcome()).isEqualTo(DatasetReport.Outcome.APPLIED);
        assertThat(report.knowledgeBase().documentsAdded()).containsExactly("extra-test-document");
        assertThat(report.knowledgeBase().documentsRemoved()).isEmpty();
        assertThat(report.knowledgeBase().documents()).isEqualTo(DOCUMENTS + 1);
        assertThat(report.knowledgeBase().passages()).isGreaterThan(baseline);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages WHERE document_id = 'extra-test-document'",
                Integer.class)).isPositive();
        assertThat(report.recommenderRefreshed()).isNull(); // the careers did not change
    }

    @Test
    void removingADocumentRemovesItsPassages() throws IOException {
        service.importCopy();
        int baseline = jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class);
        Path copy = copyOfDatasets();
        String removed = anAdaptedDocument();
        removeDocument(copy, removed);
        bumpKnowledgeBaseVersion(copy, "0.3.4-test");
        int before = jdbc.queryForObject("SELECT count(*) FROM kb_passages WHERE document_id = ?", Integer.class, removed);
        assertThat(before).isPositive();

        DatasetReport report = service.importFrom(copy);

        assertThat(report.errors()).isEmpty();
        assertThat(report.knowledgeBase().documentsRemoved()).containsExactly(removed);
        assertThat(report.knowledgeBase().documents()).isEqualTo(DOCUMENTS - 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages WHERE document_id = ?", Integer.class, removed)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isLessThan(baseline);
    }

    // ===== FR-08 test 11: every structural fault is refused, and nothing changes ==============================

    @Test
    void aRegisteredDocumentWithNoFileIsRefused() throws IOException {
        refusedWith("file", copy -> Files.delete(copy.resolve("knowledge-base/documents/" + anAdaptedDocument() + ".md")),
                anAdaptedDocument());
    }

    @Test
    void aFileNoRegisterRowNamesIsRefused() throws IOException {
        refusedWith("register", copy -> Files.writeString(copy.resolve("knowledge-base/documents/stray-note.md"),
                "# Stray\n\n## One section\n\nWords.\n"), "stray-note.md");
    }

    @Test
    void aFileWithCarriageReturnsIsRefused() throws IOException {
        refusedWith("file", copy -> {
            Path file = copy.resolve("knowledge-base/documents/" + anAdaptedDocument() + ".md");
            Files.writeString(file, Files.readString(file).replace("\n", "\r\n"));
        }, anAdaptedDocument());
    }

    @Test
    void aDocumentThatIsNotGeneratedAndHasNoProvenanceRowsIsRefused() throws IOException {
        String document = anAdaptedDocument();
        refusedWith("provenance", copy -> dropLines(copy.resolve("knowledge-base/kb-provenance.csv"), document + ","), document);
    }

    @Test
    void aGeneratedDocumentNeedsNoProvenanceRowsOfItsOwn() throws IOException {
        // The 44 generated documents (career profiles, sector and field extracts) inherit theirs, as validate_kb.py
        // also holds. A generated document with no rows of its own is accepted where an adapted one is not.
        service.importCopy();
        Path copy = copyOfDatasets();
        addDocument(copy, "extra-generated-document", "generated", false);
        bumpKnowledgeBaseVersion(copy, "0.3.4-test");

        DatasetReport report = service.importFrom(copy);

        assertThat(report.errors()).isEmpty();
        assertThat(report.knowledgeBase().documentsAdded()).containsExactly("extra-generated-document");
    }

    @Test
    void aDocumentIdThatBreaksTheRuleFilesPatternIsRefused() throws IOException {
        refusedWith("document_id", copy -> addDocument(copy, "Bad_ID"), "Bad_ID");
    }

    @Test
    void aDocumentRegisteredTwiceIsRefused() throws IOException {
        String document = anAdaptedDocument();
        refusedWith("document_id", copy -> {
            Path register = copy.resolve("knowledge-base/documents.csv");
            String row = Files.readAllLines(register).stream().filter(l -> l.startsWith(document + ",")).findFirst().orElseThrow();
            Files.writeString(register, Files.readString(register) + row + "\n");
        }, document);
    }

    @Test
    void aDocumentWhoseOriginIsNotOneOfTheRuleFilesIsRefusedAndNothingChanges() throws IOException {
        // Decision 69(e): a passage's heading in the prompt names where its guidance comes from, so the register must give one
        String document = anAdaptedDocument();
        refusedWith("origin", copy -> {
            Path register = copy.resolve("knowledge-base/documents.csv");
            String row = Files.readAllLines(register).stream().filter(l -> l.startsWith(document + ",")).findFirst().orElseThrow();
            Files.writeString(register, Files.readString(register).replace(row, row.substring(0, row.lastIndexOf(',') + 1) + "france"));
        }, document);
    }

    @Test
    void aRegisterWithTheWrongColumnsIsRefused() throws IOException {
        refusedWith("header", copy -> {
            Path register = copy.resolve("knowledge-base/documents.csv");
            Files.writeString(register, Files.readString(register).replaceFirst("document_id,title", "id,title"));
        }, "knowledge-base/documents.csv");
    }

    @Test
    void provenanceRowsForADocumentThatIsNotRegisteredAreRefused() throws IOException {
        refusedWith("provenance", copy -> {
            Path file = copy.resolve("knowledge-base/kb-provenance.csv");
            Files.writeString(file, Files.readString(file) + "ghost-document,Section,SRC,p. 1,quoted,false,x,2026-01-01\n");
        }, "ghost-document");
    }

    @Test
    void changedContentUnderTheLoadedKnowledgeBaseVersionIsRefused() throws IOException {
        refusedWith("knowledge_base.kb_version", copy -> {
            Path file = copy.resolve("knowledge-base/documents/" + anAdaptedDocument() + ".md");
            Files.writeString(file, Files.readString(file) + "\nA sentence added without a new version.\n");
        }, "curation-rules.json");
    }

    @Test
    void aChangedProvenanceUnderTheLoadedVersionIsRefusedEvenWhenNoPassageTextChanged() throws IOException {
        // A document's title is part of each passage's provenance (the "Retrieved from:" line names it), so changing it
        // is a change to the knowledge base and needs a new version like any other.
        String document = anAdaptedDocument();
        refusedWith("knowledge_base.kb_version", copy -> {
            Path register = copy.resolve("knowledge-base/documents.csv");
            String row = Files.readAllLines(register).stream().filter(l -> l.startsWith(document + ",")).findFirst().orElseThrow();
            String[] cells = row.split(",", 3);
            Files.writeString(register, Files.readString(register).replace(row, cells[0] + ",A different title," + cells[2]));
        }, "curation-rules.json");
    }

    @Test
    void aCopyThatNamesAnotherEncoderIsRefusedBecauseTheEncoderIsNotChangedByAnImport() throws IOException {
        refusedWith("evaluation.encoder", copy -> {
            Path rules = copy.resolve("curation-rules.json");
            String text = Files.readString(rules);
            String changed = text.replace("\"name\": \"nomic-embed-text\"", "\"name\": \"some-other-encoder\"");
            assertThat(changed).isNotEqualTo(text);
            Files.writeString(rules, changed);
        }, "curation-rules.json");
    }

    // ===== both tests 13: a fault in one half leaves the other unchanged ======================================

    @Test
    void aCareersFaultRefusesAValidKnowledgeBaseChangeAndLeavesTheKnowledgeBaseAsItWas() throws IOException {
        service.importCopy();
        String before = fingerprint();
        Path copy = copyOfDatasets();
        addDocument(copy, "extra-test-document");
        bumpKnowledgeBaseVersion(copy, "0.3.4-test");
        replaceOnce(copy.resolve("careers.csv"), "C001,2512-12,Software Engineer,", "C001,2512-12,Software Engineer Salary Scale,");

        DatasetReport report = service.importFrom(copy);

        assertThat(report.outcome()).isEqualTo(DatasetReport.Outcome.REFUSED);
        assertThat(report.errors()).isNotEmpty().allMatch(e -> e.part().equals("careers"))
                .anyMatch(e -> e.record().contains("C001") && e.field().equals("title"));
        assertThat(report.knowledgeBase().versionAfter()).isEqualTo(report.knowledgeBase().versionBefore());
        assertThat(report.knowledgeBase().documentsAdded()).isEmpty();
        assertThat(fingerprint()).isEqualTo(before);
    }

    @Test
    void aKnowledgeBaseFaultRefusesAValidCareersImportAndLeavesTheCareersAsTheyWere() throws IOException {
        // Nothing is loaded, so the careers half would apply on its own; the knowledge base half has a fault.
        String before = fingerprint();
        Path copy = copyOfDatasets();
        Files.delete(copy.resolve("knowledge-base/documents/" + anAdaptedDocument() + ".md"));

        DatasetReport report = service.importFrom(copy);

        assertThat(report.outcome()).isEqualTo(DatasetReport.Outcome.REFUSED);
        assertThat(report.errors()).isNotEmpty().allMatch(e -> e.part().equals("knowledgeBase"));
        assertThat(report.careers().versionAfter()).isNull();
        assertThat(report.careers().added()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isZero();
        assertThat(fingerprint()).isEqualTo(before);
        assertThat(recommender.refreshes).isZero();
    }

    @Test
    void aCopyThatCannotBeReadIsRefusedWithAReasonNotAFault() {
        service.importCopy();
        String before = fingerprint();

        DatasetReport report = service.importFrom(FIXTURE);

        assertThat(report.outcome()).isEqualTo(DatasetReport.Outcome.REFUSED);
        assertThat(report.errors()).singleElement().satisfies(e -> {
            assertThat(e.part()).isEqualTo("copy");
            assertThat(e.message()).contains("cannot be read");
        });
        assertThat(report.careers().active()).isEqualTo(CAREERS);
        assertThat(fingerprint()).isEqualTo(before);
    }

    // ===== FR-08 test 12: a model failure part way ===============================================================

    @Test
    void aModelFailurePartWayLeavesBothHalvesAsTheyWereAndTheNextImportSucceeds() throws Exception {
        encoder.failAfterBatches = 3;
        String before = fingerprint();

        asAdmin(post("/api/admin/datasets/import")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("The model server is not available, so the knowledge base could "
                        + "not be embedded. Nothing was changed."));

        assertThat(fingerprint()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isZero(); // the careers waited too
        assertThat(recommender.refreshes).isZero();

        encoder.failAfterBatches = -1;
        asAdmin(post("/api/admin/datasets/import")).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("APPLIED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isGreaterThan(DOCUMENTS);
    }

    // ===== test 14: one import at a time ========================================================================

    @Test
    void aSecondImportWhileOneRunsGets409AndTheFirstCompletesUnharmed() throws Exception {
        encoder.entered = new CountDownLatch(1);
        encoder.release = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<DatasetReport> first = pool.submit(() -> service.importCopy());
            assertThat(encoder.entered.await(30, TimeUnit.SECONDS)).as("the first import reached the encoder").isTrue();

            asAdmin(post("/api/admin/datasets/import")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("An import is already running. Nothing was changed."));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isZero();

            encoder.release.countDown();
            assertThat(first.get(60, TimeUnit.SECONDS).outcome()).isEqualTo(DatasetReport.Outcome.APPLIED);
        } finally {
            encoder.release.countDown();
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isGreaterThan(DOCUMENTS);
    }

    // ===== test 15: administrator only ==========================================================================

    @Test
    void everyEndpointRefusesAStudentAndAnAnonymousCallerAndAStudentsAttemptImportsNothing() throws Exception {
        User student = User.newStudent("student@strathmore.edu", Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        String studentToken = token("student@strathmore.edu", "student-password");

        for (String token : new String[] {null, studentToken}) {
            for (MockHttpServletRequestBuilder request : List.of(get("/api/admin/datasets"),
                    post("/api/admin/datasets/import"))) {
                if (token != null) {
                    request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                }
                mvc.perform(request).andExpect(token == null ? status().isUnauthorized() : status().isForbidden());
            }
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isZero();
        assertThat(encoder.texts.get()).isZero();
    }

    // ===== a refused report names records and fields, never values ============================================

    @Test
    void aRefusedReportNamesTheRecordAndTheFieldAndNothingElse() throws IOException {
        service.importCopy();
        Path copy = copyOfDatasets();
        replaceOnce(copy.resolve("careers.csv"), "C001,2512-12,Software Engineer,", "C001,2512-12,Software Engineer Salary Scale,");

        DatasetReport report = service.importFrom(copy);

        assertThat(report.errors()).anySatisfy(e -> {
            assertThat(e.part()).isEqualTo("careers");
            assertThat(e.record()).contains("C001");
            assertThat(e.field()).isEqualTo("title");
        });
    }

    // ===== helpers ==============================================================================================

    /** A refusal: the copy is imported over the real one, must be refused naming the field, and must change nothing. */
    private void refusedWith(String field, Mutation fault, String recordFragment) throws IOException {
        service.importCopy();
        String before = fingerprint();
        int embedded = encoder.texts.get();
        Path copy = copyOfDatasets();
        fault.apply(copy);

        DatasetReport report = service.importFrom(copy);

        assertThat(report.outcome()).isEqualTo(DatasetReport.Outcome.REFUSED);
        assertThat(report.errors()).as("the errors").anySatisfy(e -> {
            assertThat(e.field()).isEqualTo(field);
            assertThat(e.record()).contains(recordFragment);
        });
        assertThat(fingerprint()).as("nothing changed").isEqualTo(before);
        assertThat(encoder.texts.get()).as("nothing was embedded for a refused copy").isEqualTo(embedded);
    }

    @FunctionalInterface
    private interface Mutation {
        void apply(Path copy) throws IOException;
    }

    private org.springframework.test.web.servlet.ResultActions asAdmin(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token(ADMIN_EMAIL, ADMIN_PASSWORD)));
    }

    private String token(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    /** The count and a hash of both curated tables, so "unchanged" is a comparison and not an assumption. */
    private String fingerprint() {
        return jdbc.queryForObject("SELECT (SELECT count(*) || ':' || coalesce(md5(string_agg(t::text, '|' ORDER BY career_id)), '') "
                + "FROM career_records t) || ' ' || (SELECT count(*) || ':' || coalesce(md5(string_agg(passage_key || document_id "
                + "|| source_text || provenance::text, ',' ORDER BY passage_key)), '') FROM kb_passages)", String.class);
    }

    private String repositoryVersion(String key) throws IOException {
        return JsonPath.read(Files.readString(REAL.resolve("curation-rules.json")), "$." + key);
    }

    private String repositoryVersionOfKnowledgeBase() throws IOException {
        return JsonPath.read(Files.readString(REAL.resolve("curation-rules.json")), "$.knowledge_base.kb_version");
    }

    /** The first adapted (not generated) document in the real register: it has provenance rows of its own. */
    private static String anAdaptedDocument() {
        try {
            return Csv.read(Files.readString(REAL.resolve("knowledge-base/documents.csv"))).stream()
                    .filter(row -> row.get("kind").equals("adapted")).findFirst().orElseThrow().get("document_id");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A copy of the real datasets folder in the test's own temporary folder, without the planted-fault fixtures. */
    private Path copyOfDatasets() throws IOException {
        Path destination = temp.resolve("copy");
        try (Stream<Path> walk = Files.walk(REAL)) {
            for (Path source : walk.toList()) {
                Path relative = REAL.relativize(source);
                if (relative.startsWith("fixtures")) {
                    continue;
                }
                Path target = destination.resolve(relative.toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                }
            }
        }
        return destination;
    }

    private static void replaceOnce(Path file, String from, String to) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertThat(text.split(java.util.regex.Pattern.quote(from), -1)).as("occurrences of %s in %s", from, file).hasSize(2);
        Files.writeString(file, text.replace(from, to), StandardCharsets.UTF_8);
    }

    private static void dropLines(Path file, String startingWith) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<String> kept = lines.stream().filter(l -> !l.startsWith(startingWith)).toList();
        assertThat(kept.size()).as("lines starting with %s", startingWith).isLessThan(lines.size());
        Files.write(file, kept, StandardCharsets.UTF_8);
    }

    private static void bumpKnowledgeBaseVersion(Path copy, String version) throws IOException {
        replaceOnce(copy.resolve("curation-rules.json"), "\"kb_version\": \"" + kbVersionOf(copy) + "\"", "\"kb_version\": \"" + version + "\"");
    }

    private static String kbVersionOf(Path copy) throws IOException {
        return JsonPath.read(Files.readString(copy.resolve("curation-rules.json")), "$.knowledge_base.kb_version");
    }

    /** A new adapted document: a register row, its file and one provenance row. */
    private static void addDocument(Path copy, String id) throws IOException {
        addDocument(copy, id, "adapted", true);
    }

    private static void addDocument(Path copy, String id, String kind, boolean withProvenance) throws IOException {
        Path kb = copy.resolve("knowledge-base");
        Files.writeString(kb.resolve("documents.csv"), Files.readString(kb.resolve("documents.csv"))
                + id + ",A test document,cv-preparation," + kind + ",,,2026-10-09," + ("generated".equals(kind) ? "dataset" : "international")
                + "\n");
        // The chunker never indexes a document's last non-empty line (its footer), as in every real document, so the
        // body needs a line of its own above one.
        Files.writeString(kb.resolve("documents/" + id + ".md"), "# A test document\n\n## One section\n\n"
                + "A few plain words so that the chunker has something to hold.\n\n*A footer line.*\n");
        if (withProvenance) {
            Files.writeString(kb.resolve("kb-provenance.csv"), Files.readString(kb.resolve("kb-provenance.csv"))
                    + id + ",One section,TEST,p. 1,quoted,false,Test,2026-10-09\n");
        }
    }

    private static void removeDocument(Path copy, String id) throws IOException {
        Path kb = copy.resolve("knowledge-base");
        dropLines(kb.resolve("documents.csv"), id + ",");
        dropLines(kb.resolve("kb-provenance.csv"), id + ",");
        Files.delete(kb.resolve("documents/" + id + ".md"));
    }

    /** What curation does when C017 is retired: a new careers version, its profile gone, every other profile re-dated. */
    private static void retireC017(Path copy) throws IOException {
        String row = Files.readAllLines(copy.resolve("careers.csv")).stream().filter(l -> l.startsWith("C017,")).findFirst().orElseThrow();
        replaceOnce(copy.resolve("careers.csv"), row, row.substring(0, row.lastIndexOf(',')) + ",retired");
        replaceOnce(copy.resolve("curation-rules.json"), "\"dataset_version\": \"" + DATASET_VERSION + "\"", "\"dataset_version\": \"0.2.1-test\"");
        bumpKnowledgeBaseVersion(copy, "0.3.4-test");
        Path kb = copy.resolve("knowledge-base");
        dropLines(kb.resolve("documents.csv"), "profile-c017,");
        Files.delete(kb.resolve("documents/profile-c017.md"));
        try (Stream<Path> documents = Files.list(kb.resolve("documents"))) {
            for (Path document : documents.filter(d -> d.getFileName().toString().startsWith("profile-")).toList()) {
                Files.writeString(document, Files.readString(document).replace("dataset version " + DATASET_VERSION, "dataset version 0.2.1-test"));
            }
        }
    }
}
