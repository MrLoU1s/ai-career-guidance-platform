package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** The request the measured configuration used, and every way the answer can be unusable. No Ollama needed. */
class OllamaEmbeddingClientTest {

    private MockRestServiceServer server;
    private OllamaEmbeddingClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama:11434");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OllamaEmbeddingClient(builder.build(), "nomic-embed-text");
    }

    @Test
    void sendsTheRawTextsToApiEmbedAndReturnsOneVectorEachInOrder() {
        server.expect(requestTo("http://ollama:11434/api/embed"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"model\":\"nomic-embed-text\",\"input\":[\"first\",\"second\"]}", true))
                .andRespond(withSuccess("{\"model\":\"nomic-embed-text\",\"embeddings\":[[0.6,0.8],[1.0,0.0]],"
                        + "\"total_duration\":1}", MediaType.APPLICATION_JSON));

        List<float[]> vectors = client.embed(List.of("first", "second"));

        assertThat(vectors).containsExactly(new float[] {0.6f, 0.8f}, new float[] {1.0f, 0.0f});
        server.verify();
    }

    @Test
    void aWrongNumberOfVectorsIsAnUnusableAnswer() {
        server.expect(requestTo("http://ollama:11434/api/embed"))
                .andRespond(withSuccess("{\"embeddings\":[[1.0]]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.embed(List.of("a", "b"))).isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void aServerErrorMeansTheModelIsUnavailable() {
        server.expect(requestTo("http://ollama:11434/api/embed")).andRespond(withServerError());

        assertThatThrownBy(() -> client.embed(List.of("a"))).isInstanceOf(ModelUnavailableException.class);
    }
}
