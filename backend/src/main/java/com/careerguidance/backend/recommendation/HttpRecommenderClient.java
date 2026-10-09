package com.careerguidance.backend.recommendation;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * IR-03 over HTTP to the recommender service, by its Compose service name. Two clients because a refresh encodes
 * every career and may take much longer than a ranking. No message carries the request body: a ranking request
 * holds a student's profile (DR-04).
 */
public class HttpRecommenderClient implements RecommenderClient {

    private final RestClient ranking;
    private final RestClient refreshing;

    public HttpRecommenderClient(RestClient ranking, RestClient refreshing) {
        this.ranking = ranking;
        this.refreshing = refreshing;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RankResponse(@JsonProperty("dataset_version") String datasetVersion, List<Ranked> results) {
    }

    @Override
    public void refresh(RefreshRequest request) {
        try {
            refreshing.post().uri("/refresh").body(request).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw new UnavailableException("the recommender could not be refreshed: " + e.getClass().getSimpleName(), e);
        }
    }

    @Override
    public List<Ranked> rank(RankRequest request) {
        RankResponse response;
        try {
            response = ranking.post().uri("/rank").body(request).retrieve().body(RankResponse.class);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
                throw new StaleException("the recommender does not hold dataset " + request.datasetVersion());
            }
            throw new UnavailableException("the recommender refused the ranking: " + e.getStatusCode(), e);
        } catch (RestClientException e) {
            throw new UnavailableException("the recommender did not rank: " + e.getClass().getSimpleName(), e);
        }
        if (response == null || response.results() == null
                || !request.datasetVersion().equals(response.datasetVersion())) {
            throw new UnavailableException("the recommender answered with an unusable ranking");
        }
        return List.copyOf(response.results());
    }
}
