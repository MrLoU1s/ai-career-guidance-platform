package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.recommendation.RecommenderClient.CareerText;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.RankRequest;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;
import com.careerguidance.backend.recommendation.RecommenderClient.RefreshRequest;

/** IR-03's wire format (Part 3 of the specification) and every way an answer can be unusable. No service needed. */
class HttpRecommenderClientTest {

    private MockRestServiceServer server;
    private HttpRecommenderClient client;

    private static final RankRequest RANK = new RankRequest("0.2.0", 5,
            new ProfileAttributes("Bachelor of Laws", List.of(), List.of("Critical Thinking"), List.of()));

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://recommender:8000");
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient rest = builder.build();
        client = new HttpRecommenderClient(rest, rest);
    }

    @Test
    void aRankingRequestCarriesTheProfileAndNothingElse() {
        server.expect(requestTo("http://recommender:8000/rank"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"dataset_version\":\"0.2.0\",\"top_n\":5,\"profile\":{\"programme\":"
                        + "\"Bachelor of Laws\",\"courses\":[],\"declared_skills\":[\"Critical Thinking\"],"
                        + "\"interests\":[]}}", true))
                .andRespond(withSuccess("{\"dataset_version\":\"0.2.0\",\"results\":[{\"career_id\":\"C010\","
                        + "\"similarity\":0.7123456789012345},{\"career_id\":\"C011\",\"similarity\":0.61}]}",
                        MediaType.APPLICATION_JSON));

        List<Ranked> ranked = client.rank(RANK);

        assertThat(ranked).containsExactly(new Ranked("C010", 0.7123456789012345), new Ranked("C011", 0.61));
        server.verify();
    }

    @Test
    void anAspirationRankingCarriesTheNoteAndNoProfileKeyAndAProfileRankingNoAspirationKey() {
        // strict JSON comparison: an extra key, even null, fails (the recommender refuses both together, Decision 73)
        server.expect(requestTo("http://recommender:8000/rank"))
                .andExpect(content().json("{\"dataset_version\":\"0.2.0\",\"top_n\":5,\"aspiration\":\"wildlife and data\"}", true))
                .andRespond(withSuccess("{\"dataset_version\":\"0.2.0\",\"results\":[{\"career_id\":\"C048\",\"similarity\":0.7}]}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.rank(RankRequest.ofAspiration("0.2.0", 5, "wildlife and data"))).containsExactly(new Ranked("C048", 0.7));
        server.verify();
    }

    @Test
    void aRefreshCarriesOnlyTheEncodedFieldsOfEachCareer() {
        server.expect(requestTo("http://recommender:8000/refresh"))
                .andExpect(content().json("{\"dataset_version\":\"0.2.0\",\"encoder\":\"nomic-embed-text\","
                        + "\"dimensions\":768,\"encoded_fields\":[\"title\",\"description\",\"required_skills\","
                        + "\"related_fields\"],\"profile_fields\":[\"programme\",\"courses\",\"declared_skills\","
                        + "\"interests\"],\"careers\":[{\"career_id\":\"C001\",\"title\":\"t\",\"description\":\"d\","
                        + "\"required_skills\":\"s\",\"related_fields\":\"f\"}]}", true))
                .andRespond(withSuccess("{\"dataset_version\":\"0.2.0\",\"careers\":1}", MediaType.APPLICATION_JSON));

        client.refresh(new RefreshRequest("0.2.0", "nomic-embed-text", 768,
                List.of("title", "description", "required_skills", "related_fields"),
                List.of("programme", "courses", "declared_skills", "interests"),
                List.of(new CareerText("C001", "t", "d", "s", "f"))));

        server.verify();
    }

    @Test
    void a409MeansTheRecommenderIsStale() {
        server.expect(requestTo("http://recommender:8000/rank")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body("{\"detail\":\"not loaded\",\"held_version\":null}"));

        assertThatThrownBy(() -> client.rank(RANK)).isInstanceOf(RecommenderClient.StaleException.class);
    }

    @Test
    void aServerErrorMeansUnavailable() {
        server.expect(requestTo("http://recommender:8000/rank")).andRespond(withServerError());

        assertThatThrownBy(() -> client.rank(RANK)).isInstanceOf(RecommenderClient.UnavailableException.class);
    }

    @Test
    void anAnswerForAnotherVersionIsUnusable() {
        server.expect(requestTo("http://recommender:8000/rank")).andRespond(withSuccess(
                "{\"dataset_version\":\"0.1.0\",\"results\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.rank(RANK)).isInstanceOf(RecommenderClient.UnavailableException.class);
    }

    @Test
    void aFailedRefreshIsUnavailable() {
        server.expect(requestTo("http://recommender:8000/refresh")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.refresh(new RefreshRequest("0.2.0", "e", 1, List.of("title"),
                List.of("programme"), List.of()))).isInstanceOf(RecommenderClient.UnavailableException.class);
    }
}
