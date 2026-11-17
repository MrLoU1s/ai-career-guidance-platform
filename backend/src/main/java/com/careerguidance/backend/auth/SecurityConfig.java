package com.careerguidance.backend.auth;

import java.time.Clock;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import com.careerguidance.backend.user.UserRepository;

import tools.jackson.databind.json.JsonMapper;

/**
 * FR-01 and NFR-05. Stateless bearer tokens issued with Spring Security's own {@link JwtEncoder} and
 * validated by the OAuth2 resource server's {@link JwtDecoder} (Decision 39).
 *
 * <p>The URL rules below only separate public endpoints from signed-in ones. <b>Which role</b> may call
 * an endpoint is decided by {@code @PreAuthorize} on the controller, which is why
 * {@link EnableMethodSecurity} must be present: without it those annotations silently do nothing.
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties({ AuthProperties.class, AdminProperties.class, SignInLimitProperties.class,
        PasswordCheckProperties.class, HttpGoogleIdentity.Properties.class })
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter,
            JsonMapper json) throws Exception {
        http
                // Tokens travel in the Authorization header, never in a cookie, so a browser cannot be
                // tricked into sending one: cross-site request forgery does not apply.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register",
                                "/api/auth/password-reset", "/api/auth/password", "/api/auth/restore",
                                "/api/auth/code/verify", "/api/auth/google/complete").permitAll()
                        // Decision 134: which sign-in ways are offered, and Google's start and return (the browser arrives at
                        // both without a token; each checks its own state)
                        .requestMatchers(HttpMethod.GET, "/api/auth/providers", "/api/auth/google/start",
                                "/api/auth/google/callback").permitAll()
                        // The Compose health check; Caddy does not route /actuator at all.
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // Where the servlet container forwards errors; must not itself demand a token.
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(ProblemResponses.entryPoint(json))
                        .accessDeniedHandler(ProblemResponses.accessDeniedHandler(json)))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(ProblemResponses.entryPoint(json))
                        .accessDeniedHandler(ProblemResponses.accessDeniedHandler(json)));
        return http.build();
    }

    /** The role claim becomes the single authority {@code ROLE_STUDENT} or {@code ROLE_ADMINISTRATOR}. */
    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(TokenService.ROLE_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    SecretKey tokenSigningKey(AuthProperties properties) {
        if (properties.signingKey() == null || properties.signingKey().isBlank()) {
            throw new IllegalStateException(
                    "app.auth.signing-key is not set. Supply JWT_SIGNING_KEY in .env (base64, at least 32 bytes).");
        }
        byte[] key = Base64.getDecoder().decode(properties.signingKey().strip());
        if (key.length < 32) {
            throw new IllegalStateException("app.auth.signing-key must decode to at least 32 bytes for HS256.");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey tokenSigningKey) {
        return NimbusJwtEncoder.withSecretKey(tokenSigningKey).algorithm(MacAlgorithm.HS256).build();
    }

    /** Signature, expiry, and then the account's current state (FR-01 rules 4 and 5). */
    @Bean
    JwtDecoder jwtDecoder(SecretKey tokenSigningKey, UserRepository users) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(tokenSigningKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), new AccountStateValidator(users)));
        return decoder;
    }

    /** Spring Security's delegating encoder (bcrypt today, with the algorithm recorded in each hash). */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** Google sign-in over Google's own endpoints (Decision 134); tests replace it, so none calls Google. */
    @Bean
    GoogleIdentity googleIdentity(HttpGoogleIdentity.Properties properties) {
        return new HttpGoogleIdentity(properties);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
