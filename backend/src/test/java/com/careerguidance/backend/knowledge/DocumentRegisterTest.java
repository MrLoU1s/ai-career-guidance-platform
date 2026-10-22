package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Decision 69(e): the register says where each document's guidance comes from, and the words that follow a passage's title in the
 * prompt are rule 4's own. Read from the real register, so a document added without an origin is caught here as well as by the
 * curation validator and by the import.
 */
class DocumentRegisterTest {

    private static final DocumentRegister REGISTER = DocumentRegister.load(Path.of("../datasets"));

    @Test
    void theUkGuidanceIsLabelledUkAndTheDocumentsFromMoreThanOneCountryInternational() {
        assertThat(REGISTER.origin("star-method")).isEqualTo("uk");
        assertThat(REGISTER.originLabel("star-method")).isEqualTo("UK guidance");
        assertThat(REGISTER.originLabel("common-interview-questions")).isEqualTo("UK guidance");
        // a Canadian textbook beside the UK pages: not purely UK, so international
        assertThat(REGISTER.origin("cv-content")).isEqualTo("international");
        assertThat(REGISTER.originLabel("cv-content")).isEqualTo("international guidance");
        assertThat(REGISTER.originLabel("career-capability-and-reflection")).isEqualTo("international guidance");
    }

    @Test
    void theKenyanDocumentsAreLabelledAKenyanSource() {
        assertThat(REGISTER.originLabel("knqf-framework-and-levels")).isEqualTo("Kenyan source");
        assertThat(REGISTER.originLabel("cv-kenyan-recruiter-advice")).isEqualTo("Kenyan source");
    }

    @Test
    void aGeneratedDocumentHasTheOriginDatasetAndNoLabel() {
        assertThat(REGISTER.origin("profile-c001")).isEqualTo("dataset");
        assertThat(REGISTER.originLabel("profile-c001")).isNull();
        assertThat(REGISTER.originLabel("sector-a")).isNull();
        // the platform guide (Decision 81(d)) says it is about the platform, so it never passes as career guidance
        assertThat(REGISTER.origin("platform-guide")).isEqualTo("platform");
        assertThat(REGISTER.originLabel("platform-guide")).isEqualTo("about this platform");
    }

    @Test
    void aDocumentTheRegisterDoesNotListHasNoLabel() {
        assertThat(REGISTER.origin("not-a-document")).isNull();
        assertThat(REGISTER.originLabel("not-a-document")).isNull();
    }

    @Test
    void everyRegisteredDocumentHasAnOriginFromTheRuleFile() throws Exception {
        for (var row : Csv.read(java.nio.file.Files.readString(Path.of("../datasets/knowledge-base/documents.csv")))) {
            assertThat(row.get("origin")).as(row.get("document_id")).isIn("uk", "international", "kenya", "dataset", "platform");
            assertThat(row.get("origin").equals("dataset")).as(row.get("document_id") + " is dataset only if generated")
                    .isEqualTo(row.get("kind").equals("generated"));
            assertThat(row.get("origin").equals("platform")).as(row.get("document_id") + " is platform only if the platform guide")
                    .isEqualTo(row.get("category").equals("platform-guide"));
        }
    }

    @Test
    void aPassageKeyBelongsToTheSectionBeforeItsChunkNumber() {
        assertThat(RetrievalService.sectionOf("star-method#how-to-use-it#0")).isEqualTo("star-method#how-to-use-it");
        assertThat(RetrievalService.sectionOf("star-method#how-to-use-it#12")).isEqualTo("star-method#how-to-use-it");
    }
}
