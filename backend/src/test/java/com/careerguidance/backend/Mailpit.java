package com.careerguidance.backend;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;

/**
 * Reads what Mailpit received through its HTTP API. Sending is asynchronous (after commit, on another
 * thread), so reads wait until the expected number of messages has arrived.
 */
public class Mailpit {

    public record Message(String to, String subject, String text) {
    }

    private final String baseUrl;
    private final HttpClient http = HttpClient.newHttpClient();

    Mailpit(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public void deleteAll() {
        send(HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/messages")).DELETE().build());
    }

    public int count() {
        return JsonPath.read(get("/api/v1/messages"), "$.total");
    }

    /** Waits for exactly {@code expected} messages and returns them, newest first. */
    public List<Message> awaitMessages(int expected) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (count() < expected) {
            if (Instant.now().isAfter(deadline)) {
                throw new AssertionError("expected " + expected + " message(s), Mailpit has " + count());
            }
            pause(100);
        }
        List<Map<String, Object>> summaries = JsonPath.read(get("/api/v1/messages"), "$.messages");
        return summaries.stream().map(summary -> {
            String id = (String) summary.get("ID");
            String detail = get("/api/v1/message/" + id);
            List<String> to = JsonPath.read(detail, "$.To[*].Address");
            return new Message(to.getFirst(), JsonPath.read(detail, "$.Subject"), JsonPath.read(detail, "$.Text"));
        }).toList();
    }

    /** For "nothing is sent": gives an asynchronous send time to arrive, then reports the count. */
    public int countAfterSettling() {
        pause(1500);
        return count();
    }

    /** The token from the link a message carries: {@code .../set-password#token=<token>}. */
    public static String tokenIn(Message message) {
        int start = message.text().indexOf("#token=");
        if (start < 0) {
            throw new AssertionError("no set-password link in the message");
        }
        String rest = message.text().substring(start + "#token=".length());
        return rest.split("\\s", 2)[0];
    }

    private String get(String path) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build());
    }

    private String send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString()).body();
        }
        catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
