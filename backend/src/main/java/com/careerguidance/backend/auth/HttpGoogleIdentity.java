package com.careerguidance.backend.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Google sign-in over Google's own two endpoints (Decision 134; sprint-8e-specification.md, rules G1 to G5): the browser is sent to the
 * authorisation address, and the code it returns with is exchanged here, with the client's secret, for an identity token, which is
 * checked in full before anyone is named. The scopes asked are {@code openid email profile} and nothing else.
 *
 * <p>Nothing about the student is sent to Google: the exchange carries the code Google itself issued, the client's id and secret and the
 * callback's address. Nothing here logs a code, a token, an address or a name.
 */
public class HttpGoogleIdentity implements GoogleIdentity {

    /** {@code GOOGLE_CLIENT_ID} and {@code GOOGLE_CLIENT_SECRET}; with either empty, Google sign-in is not offered. */
    @ConfigurationProperties("app.google")
    public record Properties(String clientId, String clientSecret) {

        boolean complete() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        }
    }

    static final String AUTHORISE = "https://accounts.google.com/o/oauth2/v2/auth";
    static final String TOKEN = "https://oauth2.googleapis.com/token";
    static final String KEYS = "https://www.googleapis.com/oauth2/v3/certs";
    static final List<String> ISSUERS = List.of("https://accounts.google.com", "accounts.google.com");
    static final String SCOPES = "openid email profile";

    private static final Logger log = LoggerFactory.getLogger(HttpGoogleIdentity.class);

    private final Properties properties;
    private final RestClient http;
    private volatile JwtDecoder decoder;

    public HttpGoogleIdentity(Properties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public boolean offered() {
        return properties.complete();
    }

    @Override
    public String authorisationAddress(String redirectUri, String state, String nonce) {
        return AUTHORISE + "?response_type=code"
                + "&client_id=" + encode(properties.clientId().strip())
                + "&redirect_uri=" + encode(redirectUri)
                + "&scope=" + encode(SCOPES)
                + "&state=" + encode(state)
                + "&nonce=" + encode(nonce)
                + "&prompt=select_account";
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<Person> exchange(String code, String redirectUri, String nonce) {
        if (!offered() || code == null || code.isBlank()) {
            return Optional.empty();
        }
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            form.add("client_id", properties.clientId().strip());
            form.add("client_secret", properties.clientSecret().strip());
            form.add("redirect_uri", redirectUri);
            Map<String, Object> reply = http.post().uri(TOKEN).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(Map.class);
            Object idToken = reply == null ? null : reply.get("id_token");
            if (!(idToken instanceof String token)) {
                return Optional.empty();
            }
            return personOf(decoder().decode(token), nonce);
        } catch (RuntimeException e) {
            // the exception's message can carry the request, so only its type is logged
            log.warn("A Google sign-in could not be completed ({}).", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** The person an identity token names, once its nonce and its verified email are checked; the decoder has checked the rest. */
    static Optional<Person> personOf(Jwt token, String nonce) {
        if (nonce == null || !nonce.equals(token.getClaimAsString("nonce"))) {
            return Optional.empty();
        }
        Object verified = token.getClaims().get("email_verified");
        boolean isVerified = Boolean.TRUE.equals(verified) || "true".equals(verified);
        String email = token.getClaimAsString("email");
        if (!isVerified || email == null || email.isBlank() || email.length() > 254 || !email.contains("@")) {
            return Optional.empty();
        }
        String name = token.getClaimAsString("name");
        return Optional.of(new Person(email.strip(), name == null ? "" : name.strip()));
    }

    /** Google's signature (its published keys, fetched and cached by the decoder), the expiry, the issuer and this client as audience. */
    private JwtDecoder decoder() {
        JwtDecoder found = decoder;
        if (found == null) {
            NimbusJwtDecoder built = NimbusJwtDecoder.withJwkSetUri(KEYS).build();
            built.setJwtValidator(validator(properties.clientId().strip()));
            decoder = built;
            found = built;
        }
        return found;
    }

    static OAuth2TokenValidator<Jwt> validator(String clientId) {
        OAuth2TokenValidator<Jwt> issuer = token -> ISSUERS.contains(token.getClaimAsString("iss"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "The token is not Google's.", null));
        OAuth2TokenValidator<Jwt> audience = token -> token.getAudience() != null && token.getAudience().contains(clientId)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "The token was made for another client.", null));
        return new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(), issuer, audience);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
