package com.careerguidance.backend.recommendation;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The backend's side of IR-03 (Decision 56; {@code recommender-sprint-specification.md} Part 3). An interface so no
 * test needs the recommender or Ollama (AGENTS.md section 8); {@link HttpRecommenderClient} is the real one.
 * The wire format is snake_case, the recommender service's own.
 */
public interface RecommenderClient {

    /** Has the recommender encode these active careers and hold them under {@code datasetVersion}. */
    void refresh(RefreshRequest request);

    /**
     * Ranks the held careers against a profile. Throws {@link StaleException} when the recommender holds nothing
     * or another version, and {@link UnavailableException} for anything else that prevents a ranking.
     */
    List<Ranked> rank(RankRequest request);

    /**
     * The fused method (Decision 94 option 2) adds the encoder's task labels; the sealed method sends none, and the fields that are
     * absent are left out of the request, so a sealed refresh is byte for byte what it was before version 2.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RefreshRequest(
            @JsonProperty("dataset_version") String datasetVersion,
            @JsonProperty("encoder") String encoder,
            @JsonProperty("dimensions") int dimensions,
            @JsonProperty("encoded_fields") List<String> encodedFields,
            @JsonProperty("profile_fields") List<String> profileFields,
            @JsonProperty("careers") List<CareerText> careers,
            @JsonProperty("document_prefix") String documentPrefix,
            @JsonProperty("query_prefix") String queryPrefix) {

        public RefreshRequest(String datasetVersion, String encoder, int dimensions, List<String> encodedFields,
                List<String> profileFields, List<CareerText> careers) {
            this(datasetVersion, encoder, dimensions, encodedFields, profileFields, careers, null, null);
        }
    }

    /**
     * Only the fields that may be encoded: no flags or provenance are ever sent (P2; Decision 46). The fused method also sends the
     * career's whole text ({@link CareerDocuments}), which carries its entry route's first clause (Decision 94 option 1); the sealed
     * method sends none, and the field is then left out.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CareerText(
            @JsonProperty("career_id") String careerId,
            @JsonProperty("title") String title,
            @JsonProperty("description") String description,
            @JsonProperty("required_skills") String requiredSkills,
            @JsonProperty("related_fields") String relatedFields,
            @JsonProperty("document") String document) {

        public CareerText(String careerId, String title, String description, String requiredSkills, String relatedFields) {
            this(careerId, title, description, requiredSkills, relatedFields, null);
        }
    }

    /**
     * What to rank against, exactly one of: a profile, the student's own words (Decision 73), the query composed from everything the
     * student confirmed, or careers to be like (Decision 94 options 3 and 4). The ones that are absent are left out of the request, so
     * a request for a profile is byte for byte what it was before the others existed.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RankRequest(
            @JsonProperty("dataset_version") String datasetVersion,
            @JsonProperty("top_n") int topN,
            @JsonProperty("profile") ProfileAttributes profile,
            @JsonProperty("aspiration") String aspiration,
            @JsonProperty("query") String query,
            @JsonProperty("like") List<String> like) {

        public RankRequest(String datasetVersion, int topN, ProfileAttributes profile) {
            this(datasetVersion, topN, profile, null, null, null);
        }

        static RankRequest ofAspiration(String datasetVersion, int topN, String aspiration) {
            return new RankRequest(datasetVersion, topN, null, aspiration, null, null);
        }

        static RankRequest ofQuery(String datasetVersion, int topN, String query) {
            return new RankRequest(datasetVersion, topN, null, null, query, null);
        }

        static RankRequest ofLike(String datasetVersion, int topN, List<String> like) {
            return new RankRequest(datasetVersion, topN, null, null, null, List.copyOf(like));
        }
    }

    /** The three written attribute groups of FR-02. There is no field for route preferences (Decision 46(a)). */
    record ProfileAttributes(
            @JsonProperty("programme") String programme,
            @JsonProperty("courses") List<String> courses,
            @JsonProperty("declared_skills") List<String> declaredSkills,
            @JsonProperty("interests") List<String> interests) {
    }

    /** One ranked career. The similarity is for storage and evaluation only; it never reaches a response. */
    record Ranked(@JsonProperty("career_id") String careerId, @JsonProperty("similarity") double similarity) {
    }

    /** The recommender holds no careers, or holds a different dataset version from the one expected. */
    class StaleException extends RuntimeException {

        public StaleException(String message) {
            super(message);
        }
    }

    /** The recommender cannot be reached, its encoder cannot, or it answered with something unusable. */
    class UnavailableException extends RuntimeException {

        public UnavailableException(String message) {
            super(message);
        }

        public UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
