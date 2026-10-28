package com.careerguidance.backend.conversation;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.assistant.TurnListener;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Streams one answer as Server-Sent Events (item B4; design record 3.7): plain HTTP, one direction, through the same
 * origin and the same proxy. The events are {@code status} (a step), {@code delta} (a piece of the answer), {@code reset} (the
 * pieces so far were not the answer: the model went on to call a tool, Decision 92(a)), {@code done}
 * (the stored message, which replaces the streamed text) and {@code error} (the status and words the plain endpoint would
 * have sent).
 *
 * <p>The answer is produced on a thread of its own and the request thread only writes what that thread reports. So a
 * student who leaves the screen, or whose connection drops, does not stop the answer: it completes and is stored, and the
 * existing answer-status call and message list show it on return. The generation guard's slot belongs to that thread,
 * not to the connection. While it waits the request thread sends a comment every 8 seconds, which keeps a proxy from closing
 * an idle connection and is how a closed one is noticed. The browser treats 20 seconds with nothing at all as a stalled
 * connection and reads the stored answer instead (ledger V-31; Decision 97), so the beat must stay well under that.
 */
@Component
public class AnswerStreamer {

    /** What is streamed: it reports to the listener as it runs and returns the stored message. */
    public interface Work {
        MessageView run(TurnListener listener) throws Exception;
    }

    private static final String END = "";

    private final JsonMapper json;
    private final long heartbeatMillis;

    @Autowired
    public AnswerStreamer(JsonMapper json) {
        this(json, 8_000);
    }

    AnswerStreamer(JsonMapper json, long heartbeatMillis) {
        this.json = json;
        this.heartbeatMillis = heartbeatMillis;
    }

    /** Opens the event stream on the response and writes until the answer is done or the client has gone. */
    public void stream(HttpServletResponse response, Work work) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("text/event-stream");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        // Tells a buffering proxy (nginx-style) to pass events on as they come; Caddy flushes event streams on its own.
        response.setHeader("X-Accel-Buffering", "no");
        response.flushBuffer();
        stream(response.getOutputStream(), work);
    }

    void stream(OutputStream out, Work work) {
        LinkedBlockingQueue<String> frames = new LinkedBlockingQueue<>();
        Thread.ofVirtual().name("answer-stream").start(() -> {
            try {
                MessageView done = work.run(new TurnListener() {
                    @Override
                    public void status(Step step) {
                        frames.add(frame("status", Map.of("step", step.wire())));
                    }

                    @Override
                    public void delta(String text) {
                        frames.add(frame("delta", Map.of("text", text)));
                    }

                    @Override
                    public void reset() {
                        frames.add(frame("reset", Map.of()));
                    }
                });
                frames.add(frame("done", done));
            } catch (Throwable failure) {
                AnswerFailure why = AnswerFailure.of(failure);
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("status", why.status());
                body.put("message", why.message());
                frames.add(frame("error", body));
            } finally {
                frames.add(END);
            }
        });
        try {
            while (true) {
                String frame = frames.poll(heartbeatMillis, TimeUnit.MILLISECONDS);
                if (END.equals(frame)) {
                    return;
                }
                out.write((frame == null ? ": keepalive\n\n" : frame).getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (IOException gone) {
            // The client has left. The answer carries on on its own thread and is stored; there is no one to tell.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private String frame(String event, Object data) {
        return "event: " + event + "\ndata: " + json.writeValueAsString(data) + "\n\n";
    }
}
