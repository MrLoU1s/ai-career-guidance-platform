package com.careerguidance.backend.auth;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The address a request came from, for the sign-in limit (Decision 100(b)).
 *
 * <p>Every request reaches the backend through Caddy (the backend's port is bound to 127.0.0.1), and Caddy always
 * sets {@value #HEADER}, overwriting whatever the client sent. Caddy takes it from Cloudflare's
 * {@code CF-Connecting-IP} only when the request came from a private address, which on the server is the tunnel's
 * {@code cloudflared}; from anywhere else it uses the connection's own address (the Caddyfile's {@code servers}
 * block). A request without the header, which can only be one made on the machine itself, falls back to the
 * connection's address.
 */
public final class ClientOrigin {

    public static final String HEADER = "X-Client-IP";

    private ClientOrigin() {
    }

    public static String of(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (header != null && !header.isBlank() && header.length() <= 64) {
            return header.strip();
        }
        return request.getRemoteAddr();
    }
}
