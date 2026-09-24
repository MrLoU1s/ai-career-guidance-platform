package com.careerguidance.backend.auth;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rejections decided in the security filter chain happen before Spring MVC, so the
 * {@code @RestControllerAdvice} never sees them. These give them the same RFC 9457 body as every other
 * error, in the same shape Spring's own {@code ProblemDetail} serialises to.
 *
 * <p>The {@code WWW-Authenticate} header is written here rather than by Spring Security's bearer entry
 * point, which in 7.x always adds a {@code resource_metadata} pointer to an OAuth discovery document
 * (RFC 9728). No requirement covers discovery — this API's only client is the platform's own SPA
 * (IR-01) — and behind Caddy that pointer resolves to the frontend, not the document. It also echoes
 * the decoder's internal error text. The header here carries only what RFC 6750 needs.
 */
final class ProblemResponses {

    static final String UNAUTHENTICATED = "A valid sign-in is required.";
    static final String FORBIDDEN = "You do not have access to this resource.";

    private ProblemResponses() {
    }

    static AuthenticationEntryPoint entryPoint(JsonMapper json) {
        return (request, response, ex) -> {
            String challenge = ex instanceof OAuth2AuthenticationException oauth && oauth.getError() != null
                    ? "Bearer error=\"" + oauth.getError().getErrorCode() + "\""
                    : "Bearer";
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge);
            write(json, request, response, HttpStatus.UNAUTHORIZED, UNAUTHENTICATED);
        };
    }

    static AccessDeniedHandler accessDeniedHandler(JsonMapper json) {
        return (request, response, ex) -> write(json, request, response, HttpStatus.FORBIDDEN, FORBIDDEN);
    }

    private static void write(JsonMapper json, HttpServletRequest request, HttpServletResponse response,
            HttpStatus status, String detail) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("detail", detail);
        body.put("instance", request.getRequestURI());
        body.put("status", status.value());
        body.put("title", status.getReasonPhrase());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), body);
    }
}
