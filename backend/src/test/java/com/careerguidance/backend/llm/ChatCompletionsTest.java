package com.careerguidance.backend.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.knowledge.ModelUnavailableException;

/**
 * The one door text leaves through (Decision 90; v2 plan 6.1, 6.3, 6.8): the request it sends, what it masks, the model it chooses
 * for each use, the usage it records, the consent and budget checks in front of it, and failure. No hosted model is called.
 */
class ChatCompletionsTest {

    private static final String URL = "https://api.example.test/inference/v1/chat/completions";
    private static final long STUDENT = 42;

    private static final LlmProperties SETTINGS = new LlmProperties("https://api.example.test/inference/v1", "test-key",
            new LlmProperties.Models("chat-model", "coaching-model", "interview-model", "background-model", "interest-model",
                    "recommend-model"),
            new LlmProperties.Efforts("none", "none", "none", "low", "none", "none"), Duration.ofSeconds(5), Duration.ofSeconds(60),
            Duration.ofSeconds(180), new LlmProperties.Budget(400_000, 3_000_000));

    private MockRestServiceServer server;
    private ChatCompletions completions;
    private UsageLedger ledger;
    private ConsentGate consent;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(SETTINGS.baseUrl());
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        Map<LlmUse, RestClient> clients = new EnumMap<>(LlmUse.class);
        for (LlmUse use : LlmUse.values()) {
            clients.put(use, client);
        }
        ledger = mock(UsageLedger.class);
        consent = mock(ConsentGate.class);
        completions = new ChatCompletions(clients, SETTINGS, ledger, consent);
    }

    private static ChatCompletions.Request ask(String text) {
        return new ChatCompletions.Request(List.of(Map.of("role", "system", "content", "rules"), Map.of("role", "user", "content", text)),
                180, 0.3, null, null, null);
    }

    private static final String REPLY = """
            {"choices": [{"message": {"role": "assistant", "content": "An answer."}, "finish_reason": "stop"}],
             "usage": {"prompt_tokens": 4152, "completion_tokens": 403, "total_tokens": 4555,
                       "prompt_tokens_details": {"cached_tokens": 4012}}}""";

    // ===== the request =====================================================================================

    @Test
    void aChatRequestNamesTheChatModelTurnsThinkingOffAndCapsTheAnswer() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(content().json("""
                        {"model": "chat-model", "temperature": 0.3, "max_tokens": 180, "reasoning_effort": "none",
                         "messages": [{"role": "system", "content": "rules"}, {"role": "user", "content": "Q"}]}""", true))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        ChatCompletions.Completion completion = LlmCall.as(LlmUse.CHAT, null, () -> completions.complete(ask("Q")));

        assertThat(completion.content()).isEqualTo("An answer.");
        assertThat(completion.finishReason()).isEqualTo("stop");
        assertThat(completion.promptTokens()).isEqualTo(4152);
        assertThat(completion.cachedTokens()).isEqualTo(4012);
        assertThat(completion.completionTokens()).isEqualTo(403);
        server.verify();
    }

    @Test
    void eachUseHasItsOwnModelAndItsOwnThinkingSetting() {
        server.expect(requestTo(URL)).andExpect(content().json("{\"model\": \"coaching-model\", \"reasoning_effort\": \"none\"}"))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andExpect(content().json("{\"model\": \"background-model\", \"reasoning_effort\": \"low\"}"))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andExpect(content().json("{\"model\": \"interview-model\"}"))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        LlmCall.as(LlmUse.COACHING, STUDENT, () -> completions.complete(ask("Q")));
        LlmCall.as(LlmUse.BACKGROUND, STUDENT, () -> completions.complete(ask("Q")));
        LlmCall.as(LlmUse.INTERVIEW, STUDENT, () -> completions.complete(ask("Q")));

        server.verify();
    }

    @Test
    void aSchemaIsSentAsAStrictJsonSchemaResponseFormat() {
        Map<String, Object> schema = Map.of("type", "object", "required", List.of("content"),
                "properties", Map.of("content", Map.of("type", "array")));
        server.expect(requestTo(URL)).andExpect(content().json("""
                {"response_format": {"type": "json_schema",
                 "json_schema": {"name": "cv_review", "strict": true,
                                 "schema": {"type": "object", "required": ["content"]}}}}"""))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        completions.complete(new ChatCompletions.Request(List.of(Map.of("role", "user", "content", "cv")), 2000, 0.3, "cv_review",
                schema, null));

        server.verify();
    }

    @Test
    void toolsAreSentWhenThereAreSomeAndAToolCallComesBack() {
        server.expect(requestTo(URL)).andExpect(content().json("""
                {"tools": [{"type": "function", "function": {"name": "get_profile"}}]}"""))
                .andRespond(withSuccess("""
                        {"choices": [{"message": {"role": "assistant", "content": null,
                           "tool_calls": [{"id": "call_1", "type": "function",
                                           "function": {"name": "get_profile", "arguments": "{}"}}]},
                          "finish_reason": "tool_calls"}],
                         "usage": {"prompt_tokens": 10, "completion_tokens": 5}}""", MediaType.APPLICATION_JSON));

        ChatCompletions.Completion completion = completions.complete(new ChatCompletions.Request(
                List.of(Map.of("role", "user", "content", "Who am I?")), 200, null, null, null,
                List.of(Map.of("type", "function", "function", Map.of("name", "get_profile")))));

        assertThat(completion.finishReason()).isEqualTo("tool_calls");
        assertThat(completion.toolCalls()).containsExactly(new ChatCompletions.ToolCall("call_1", "get_profile", "{}"));
    }

    // ===== privacy (item 1.7) ==============================================================================

    @Test
    void noEmailPhoneOrIdentityNumberReachesTheProviderInAnyMessage() {
        server.expect(requestTo(URL))
                .andExpect(content().string(not(containsString("jane.wanjiru@strathmore.edu"))))
                .andExpect(content().string(not(containsString("712 345 678"))))
                .andExpect(content().string(not(containsString("23456789"))))
                .andExpect(content().string(containsString("[email removed]")))
                .andExpect(content().string(containsString("[phone removed]")))
                .andExpect(content().string(containsString("[ID number removed]")))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        completions.complete(new ChatCompletions.Request(List.of(
                Map.of("role", "system", "content", "Reply to jane.wanjiru@strathmore.edu"),
                Map.of("role", "user", "content", "I am on +254 712 345 678 and my ID number is 23456789"),
                Map.of("role", "assistant", "content", "Noted, 0712345678."),
                Map.of("role", "user", "content", "thanks")), 100, null, null, null, null));

        server.verify();
    }

    @Test
    void theSessionAffinityHeaderIsAHashAndCarriesNoAccountNumber() {
        List<String> seen = new ArrayList<>();
        server.expect(requestTo(URL)).andExpect(request -> seen.add(request.getHeaders().getFirst("x-session-affinity")))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        LlmCall.as(LlmUse.CHAT, STUDENT, () -> completions.complete(ask("Q")));

        assertThat(seen.getFirst()).matches("[0-9a-f]{16}").doesNotContain("42");
    }

    // ===== usage, consent and budgets ======================================================================

    @Test
    void theTokensOfACallAreRecordedForTheStudentTheUseAndTheModel() {
        server.expect(requestTo(URL)).andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        LlmCall.as(LlmUse.CHAT, STUDENT, () -> completions.complete(ask("Q")));

        verify(consent).require(STUDENT);
        verify(ledger).checkBudget(STUDENT);
        verify(ledger).record(STUDENT, LlmUse.CHAT, "chat-model", 4152, 4012, 403);
    }

    @Test
    void aStudentWhoHasNotAgreedToTheCurrentStatementIsRefusedBeforeAnythingIsSent() {
        doThrow(new ConsentRequiredException()).when(consent).require(STUDENT);

        assertThatThrownBy(() -> LlmCall.as(LlmUse.CHAT, STUDENT, () -> completions.complete(ask("Q"))))
                .isInstanceOf(ConsentRequiredException.class);

        server.verify();
        verify(ledger, never()).record(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void aBudgetThatIsUsedUpRefusesBeforeAnythingIsSent() {
        doThrow(BudgetReachedException.forStudent()).when(ledger).checkBudget(STUDENT);

        assertThatThrownBy(() -> LlmCall.as(LlmUse.CHAT, STUDENT, () -> completions.complete(ask("Q"))))
                .isInstanceOf(BudgetReachedException.class).hasMessage(BudgetReachedException.STUDENT_MESSAGE);

        server.verify();
    }

    @Test
    void aCallForNobodyIsNotChargedToAStudentAndNeedsNoConsent() {
        server.expect(requestTo(URL)).andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        completions.complete(ask("Q"));

        verify(consent, never()).require(org.mockito.ArgumentMatchers.anyLong());
        verify(ledger).checkBudget(null);
        verify(ledger).record(null, LlmUse.CHAT, "chat-model", 4152, 4012, 403);
    }

    // ===== streaming =======================================================================================

    @Test
    void aStreamedAnswerIsHandedOverPieceByPieceAndEndsWithItsUsage() {
        server.expect(requestTo(URL)).andExpect(content().json("""
                {"stream": true, "stream_options": {"include_usage": true}, "model": "chat-model"}"""))
                .andRespond(withSuccess("""
                        : keepalive

                        data: {"choices": [{"delta": {"role": "assistant", "content": "Start "}}]}

                        data: {"choices": [{"delta": {"content": "with "}}]}

                        data: {"choices": [{"delta": {"content": "contact details."}, "finish_reason": "stop"}]}

                        data: {"choices": [], "usage": {"prompt_tokens": 830, "completion_tokens": 5, "prompt_tokens_details": {"cached_tokens": 512}}}

                        data: [DONE]

                        """.replace("\n                               ", " "), MediaType.TEXT_EVENT_STREAM));
        List<String> pieces = new ArrayList<>();

        ChatCompletions.Completion completion = LlmCall.as(LlmUse.CHAT, STUDENT, () -> completions.stream(ask("Q"), pieces::add));

        assertThat(pieces).containsExactly("Start ", "with ", "contact details.");
        assertThat(completion.content()).isEqualTo("Start with contact details.");
        assertThat(completion.finishReason()).isEqualTo("stop");
        assertThat(completion.promptTokens()).isEqualTo(830);
        assertThat(completion.cachedTokens()).isEqualTo(512);
        verify(ledger).record(STUDENT, LlmUse.CHAT, "chat-model", 830, 512, 5);
    }

    @Test
    void aStreamedToolCallIsAssembledFromItsPieces() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                data: {"choices": [{"delta": {"tool_calls": [{"index": 0, "id": "call_9", "function": {"name": "get_career", "arguments": "{\\"car"}}]}}]}

                data: {"choices": [{"delta": {"tool_calls": [{"index": 0, "function": {"arguments": "eer\\": \\"Actuary\\"}"}}]}, "finish_reason": "tool_calls"}]}

                data: [DONE]
                """, MediaType.TEXT_EVENT_STREAM));

        ChatCompletions.Completion completion = completions.stream(ask("Q"), piece -> { });

        assertThat(completion.toolCalls())
                .containsExactly(new ChatCompletions.ToolCall("call_9", "get_career", "{\"career\": \"Actuary\"}"));
    }

    /** E3 plan §6: the student's Stop closes the stream at the next line, keeps what was written and records an estimate. */
    @Test
    void aStopCutsTheStreamKeepsWhatWasWrittenAndRecordsAnEstimate() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                data: {"choices": [{"delta": {"content": "Start "}}]}

                data: {"choices": [{"delta": {"content": "with "}}]}

                data: {"choices": [{"delta": {"content": "contact details."}, "finish_reason": "stop"}]}

                data: [DONE]
                """, MediaType.TEXT_EVENT_STREAM));
        List<String> pieces = new ArrayList<>();
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();

        assertThatThrownBy(() -> StopSignal.watching(stop::get, () -> LlmCall.as(LlmUse.CHAT, STUDENT,
                () -> completions.stream(ask("Q"), piece -> {
                    pieces.add(piece);
                    stop.set(true);
                })))).isInstanceOfSatisfying(StopSignal.Stopped.class, stopped -> assertThat(stopped.written()).isEqualTo("Start "));

        assertThat(pieces).containsExactly("Start ");
        verify(ledger).recordEstimate(org.mockito.ArgumentMatchers.eq(STUDENT), org.mockito.ArgumentMatchers.eq(LlmUse.CHAT), any(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.eq(2));
        verify(ledger, never()).record(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    // ===== failure =========================================================================================

    @Test
    void aServerErrorAndAnErrorStatusMeanTheModelIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> completions.complete(ask("Q"))).isInstanceOf(ModelUnavailableException.class);

        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\": {\"message\": \"rate limited\"}}"));
        assertThatThrownBy(() -> completions.complete(ask("Q"))).isInstanceOf(ModelUnavailableException.class)
                .hasMessageContaining("429");

        server.reset();
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> completions.stream(ask("Q"), piece -> { })).isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void aStreamThatEndsWithoutAFinishReasonOrCarriesAnErrorIsAnUnavailableModel() {
        server.expect(requestTo(URL)).andRespond(withSuccess("data: {\"choices\": [{\"delta\": {\"content\": \"Start\"}}]}\n\n",
                MediaType.TEXT_EVENT_STREAM));
        assertThatThrownBy(() -> completions.stream(ask("Q"), piece -> { })).isInstanceOf(ModelUnavailableException.class)
                .hasMessageContaining("stopped before it finished");

        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess("data: {\"error\": {\"message\": \"overloaded\"}}\n\n",
                MediaType.TEXT_EVENT_STREAM));
        assertThatThrownBy(() -> completions.stream(ask("Q"), piece -> { })).isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void theErrorMessageNamesTheModelAndNeverThePrompt() {
        server.expect(requestTo(URL)).andRespond(withServerError());

        assertThatThrownBy(() -> completions.complete(ask("My secret question")))
                .isInstanceOf(ModelUnavailableException.class).hasMessageNotContaining("secret");
    }

    @Test
    void aTruncatedAnswerIsReportedAsCutOffByTheCap() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"choices": [{"message": {"content": "Half an"}, "finish_reason": "length"}], "usage": {"prompt_tokens": 1, "completion_tokens": 180}}""",
                MediaType.APPLICATION_JSON));

        assertThat(completions.complete(ask("Q")).finishReason()).isEqualTo("length");
    }
}
