package com.careerguidance.backend.cvreview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.knowledge.ModelUnavailableException;

/** The request Decision 58 fixes for a review: the chat answers' model and window, the review's schema and cap. */
class OllamaCvReviewModelTest {

    private static final GenerationProperties CHAT = new GenerationProperties("gemma4:e4b", 0.3, 180, 8192, 4, "-1m",
            Duration.ofSeconds(5), Duration.ofSeconds(180), 3, 1, 1);

    private MockRestServiceServer server;
    private OllamaCvReviewModel model;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama:11434");
        server = MockRestServiceServer.bindTo(builder).build();
        model = new OllamaCvReviewModel(builder.build(), CHAT, CvTextTest.LIMITS);
    }

    @Test
    void aReviewIsRequestedWithTheSchemaTheReviewsCapAndTheSharedWindowAndModel() {
        server.expect(requestTo("http://ollama:11434/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"model": "gemma4:e4b", "stream": false, "think": false, "keep_alive": "-1m",
                         "format": {"type": "object"},
                         "options": {"temperature": 0.3, "num_predict": 1000, "num_ctx": 8192, "num_thread": 4},
                         "messages": [{"role": "system", "content": "rules"}, {"role": "user", "content": "cv"}]}""",
                        true))
                .andRespond(withSuccess("""
                        {"message": {"role": "assistant", "content": "{}"}, "done_reason": "stop",
                         "prompt_eval_count": 2398, "eval_count": 383}""", MediaType.APPLICATION_JSON));

        CvReviewModel.Reply reply = model.review(List.of(new ChatMessage("system", "rules"),
                new ChatMessage("user", "cv")), Map.of("type", "object"));

        assertThat(reply).isEqualTo(new CvReviewModel.Reply("{}", "stop", 2398, 383));
        server.verify();
    }

    @Test
    void aServerErrorMeansTheModelIsUnavailable() {
        server.expect(requestTo("http://ollama:11434/api/chat")).andRespond(withServerError());

        assertThatThrownBy(() -> model.review(List.of(new ChatMessage("user", "cv")), Map.of()))
                .isInstanceOf(ModelUnavailableException.class);
    }
}
