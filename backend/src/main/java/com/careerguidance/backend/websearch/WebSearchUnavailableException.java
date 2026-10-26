package com.careerguidance.backend.websearch;

/** The web-search service could not answer: no key, a refusal, a timeout or a reply that could not be read. Names no query. */
public class WebSearchUnavailableException extends RuntimeException {

    public WebSearchUnavailableException(String message) {
        super(message);
    }

    public WebSearchUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
