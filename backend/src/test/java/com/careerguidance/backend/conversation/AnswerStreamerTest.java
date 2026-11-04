package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.assistant.TurnListener.Step;
import com.careerguidance.backend.knowledge.ModelUnavailableException;

import tools.jackson.databind.json.JsonMapper;

/**
 * The event stream (item B4): what is written, in what order, and that the answer does not depend on the connection. The
 * work is a stand-in; the engine and the model are other tests' business.
 */
class AnswerStreamerTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final AnswerStreamer streamer = new AnswerStreamer(json, 10_000);
    private final AnswerStreamer impatient = new AnswerStreamer(json, 50);

    private static MessageView stored() {
        return new MessageView(9L, "ASSISTANT", "Start with your contact details.", Instant.parse("2026-10-17T08:00:00Z"),
                List.of(new MessageView.RetrievedFrom("cv-content", "What a CV is for")));
    }

    @Test
    void stepsAndPiecesAreWrittenInOrderAndTheStoredMessageEndsTheStream() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        streamer.stream(out, listener -> {
            listener.status(Step.SEARCHING);
            listener.status(Step.WRITING);
            listener.delta("Start with ");
            listener.delta("your \"contact\" details.");
            return stored();
        });

        String text = out.toString(StandardCharsets.UTF_8);
        assertThat(text).isEqualTo("event: status\ndata: {\"step\":\"searching\"}\n\n"
                + "event: status\ndata: {\"step\":\"writing\"}\n\n"
                + "event: delta\ndata: {\"text\":\"Start with \"}\n\n"
                + "event: delta\ndata: {\"text\":\"your \\\"contact\\\" details.\"}\n\n"
                + "event: done\ndata: {\"messageId\":9,\"sender\":\"ASSISTANT\",\"content\":\"Start with your contact "
                + "details.\",\"createdAt\":\"2026-10-17T08:00:00Z\",\"retrievedFrom\":[{\"documentId\":\"cv-content\","
                + "\"title\":\"What a CV is for\"}],\"actions\":[],\"citations\":[],\"cards\":[],\"helpful\":null,"
                + "\"webSources\":[],\"rateable\":true,\"parentId\":null,\"version\":1,\"versions\":1,\"previousVersionId\":null,"
                + "\"nextVersionId\":null,\"stopped\":false,\"regenerable\":false}\n\n");
    }

    @Test
    void aFailureIsAnErrorEventWithTheStatusAndWordsOfThePlainEndpoint() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        streamer.stream(out, listener -> {
            throw new ModelUnavailableException("down");
        });
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("event: error\ndata: {\"status\":503,\"message\":"
                + "\"An answer could not be produced right now. Please try again.\"}\n\n");

        ByteArrayOutputStream busy = new ByteArrayOutputStream();
        streamer.stream(busy, listener -> {
            throw new StudentBusyException();
        });
        assertThat(busy.toString(StandardCharsets.UTF_8)).startsWith("event: error\ndata: {\"status\":429,\"message\":\""
                + StudentBusyException.MESSAGE.substring(0, 20));
    }

    @Test
    void aPracticeSessionOfVersionOneIsAnErrorEventWithItsOwnStatusAndWordsNotSomethingWentWrong() {
        ByteArrayOutputStream earlier = new ByteArrayOutputStream();
        streamer.stream(earlier, listener -> {
            throw new com.careerguidance.backend.interview.InterviewExceptions.Earlier();
        });
        assertThat(earlier.toString(StandardCharsets.UTF_8)).startsWith("event: error\ndata: {\"status\":409,\"message\":\"This practice "
                + "session was made by an earlier version");
    }

    @Test
    void aSlowAnswerIsAccompaniedByKeepAliveComments() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        impatient.stream(out, listener -> {
            Thread.sleep(220);
            return stored();
        });

        assertThat(out.toString(StandardCharsets.UTF_8)).contains(": keepalive\n\n").endsWith("\n\n")
                .contains("event: done");
    }

    @Test
    void anAnswerIsFinishedAndStoredEvenWhenTheConnectionIsGoneAtTheFirstWrite() throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean stored = new AtomicBoolean();
        OutputStream gone = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("Broken pipe");
            }
        };

        impatient.stream(gone, listener -> {
            listener.status(Step.UNDERSTANDING);
            Thread.sleep(150); // the student has left; the request thread has already stopped writing
            stored.set(true);
            finished.countDown();
            return stored();
        });

        assertThat(finished.await(5, TimeUnit.SECONDS)).as("the work ran to its end").isTrue();
        assertThat(stored).isTrue();
    }
}
