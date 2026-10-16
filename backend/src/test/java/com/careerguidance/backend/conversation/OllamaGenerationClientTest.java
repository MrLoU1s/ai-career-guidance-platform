package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.knowledge.ModelUnavailableException;

/**
 * The request Decision 48 fixes, the warm-up that keeps the model loaded, and failure. No Ollama needed. The context
 * window and thread count are in the answer and in the warm-up alike: options that differ make Ollama reload the model.
 */
class OllamaGenerationClientTest {

    private static final GenerationProperties SETTINGS = new GenerationProperties("gemma4:e4b", 0.3, 180, 8192, 4, "-1m",
            Duration.ofSeconds(5), Duration.ofSeconds(180), 3, 1, 1);

    private MockRestServiceServer server;
    private OllamaGenerationClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama:11434");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OllamaGenerationClient(builder.build(), SETTINGS);
    }

    @Test
    void anAnswerIsRequestedWithThinkingOffTheCapTheContextWindowAndNoUnloading() {
        server.expect(requestTo("http://ollama:11434/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"model": "gemma4:e4b", "stream": false, "think": false, "keep_alive": "-1m",
                         "options": {"temperature": 0.3, "num_predict": 180, "num_ctx": 8192, "num_thread": 4},
                         "messages": [{"role": "system", "content": "rules"}, {"role": "user", "content": "Q"}]}""",
                        true))
                .andRespond(withSuccess("""
                        {"message": {"role": "assistant", "content": "An answer.", "thinking": ""},
                         "done_reason": "stop", "prompt_eval_count": 830, "eval_count": 50, "total_duration": 1}""",
                        MediaType.APPLICATION_JSON));

        Generation generation = client.generate(List.of(new ChatMessage("system", "rules"), new ChatMessage("user", "Q")));

        assertThat(generation).isEqualTo(new Generation("An answer.", "stop", 830, 50));
        server.verify();
    }

    @Test
    void theWarmUpOnlyLoadsTheModelWithTheSameContextWindowAndKeepsItLoaded() {
        server.expect(requestTo("http://ollama:11434/api/chat"))
                .andExpect(content().json("""
                        {"model": "gemma4:e4b", "messages": [], "stream": false, "keep_alive": "-1m",
                         "options": {"num_ctx": 8192, "num_thread": 4}}""", true))
                .andRespond(withSuccess("{\"message\": {\"role\": \"assistant\", \"content\": \"\"}, \"done\": true}",
                        MediaType.APPLICATION_JSON));

        client.warmUp();

        server.verify();
    }

    @Test
    void aServerErrorMeansTheModelIsUnavailable() {
        server.expect(requestTo("http://ollama:11434/api/chat")).andRespond(withServerError());

        assertThatThrownBy(() -> client.generate(List.of(new ChatMessage("user", "Q"))))
                .isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void aStreamedAnswerIsReadLineByLineAndEndsWithTheCountsOfTheLastLine() {
        server.expect(requestTo("http://ollama:11434/api/chat"))
                .andExpect(content().json("""
                        {"model": "gemma4:e4b", "stream": true, "think": false, "keep_alive": "-1m",
                         "options": {"temperature": 0.3, "num_predict": 180, "num_ctx": 8192, "num_thread": 4}}"""))
                .andRespond(withSuccess("""
                        {"message": {"role": "assistant", "content": "Start "}, "done": false}
                        {"message": {"role": "assistant", "content": "with "}, "done": false}

                        {"message": {"role": "assistant", "content": "contact details."}, "done": false}
                        {"message": {"role": "assistant", "content": ""}, "done": true, "done_reason": "stop", "prompt_eval_count": 830, "eval_count": 5}
                        """, MediaType.APPLICATION_NDJSON));
        List<String> pieces = new java.util.ArrayList<>();

        Generation generation = client.generate(List.of(new ChatMessage("user", "Q")), pieces::add);

        assertThat(pieces).containsExactly("Start ", "with ", "contact details.");
        assertThat(generation).isEqualTo(new Generation("Start with contact details.", "stop", 830, 5));
        server.verify();
    }

    @Test
    void aStreamThatEndsBeforeItsLastLineOrCarriesAnErrorIsAnUnavailableModel() {
        server.expect(requestTo("http://ollama:11434/api/chat")).andRespond(withSuccess(
                "{\"message\": {\"role\": \"assistant\", \"content\": \"Start\"}, \"done\": false}\n",
                MediaType.APPLICATION_NDJSON));
        assertThatThrownBy(() -> client.generate(List.of(new ChatMessage("user", "Q")), piece -> { }))
                .isInstanceOf(ModelUnavailableException.class).hasMessageContaining("stopped before it finished");

        server.reset();
        server.expect(requestTo("http://ollama:11434/api/chat"))
                .andRespond(withSuccess("{\"error\": \"model requires more memory\"}\n", MediaType.APPLICATION_NDJSON));
        assertThatThrownBy(() -> client.generate(List.of(new ChatMessage("user", "Q")), piece -> { }))
                .isInstanceOf(ModelUnavailableException.class);

        server.reset();
        server.expect(requestTo("http://ollama:11434/api/chat")).andRespond(withServerError());
        assertThatThrownBy(() -> client.generate(List.of(new ChatMessage("user", "Q")), piece -> { }))
                .isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void noThreadCountIsSentWhenItIsLeftToOllama() {
        GenerationProperties unset = new GenerationProperties("gemma4:e4b", 0.3, 180, 8192, 0, "-1m",
                Duration.ofSeconds(5), Duration.ofSeconds(180), 3, 1, 1);

        assertThat(unset.loadOptions()).containsOnlyKeys("num_ctx");
    }
}
