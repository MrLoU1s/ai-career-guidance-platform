package com.careerguidance.backend.auth;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.SecretKey;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.account.AccountProperties;
import com.careerguidance.backend.account.FieldRejectedException;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

import tools.jackson.databind.json.JsonMapper;

/**
 * Sign in with Google (Decision 134; sprint-8e-specification.md, FR-01 rules G1 to G9), on the server and on the platform's own origin.
 *
 * <p>{@code start} sends the browser to Google; Google returns it to {@code callback}, whose address is built from {@code APP_BASE_URL}
 * and never from the request (behind the tunnel the request is plain http, and a Host header is the caller's to forge). The two are tied
 * together by a random value in a cookie only this path reads: the {@code state} sent to Google and the {@code nonce} asked for in its
 * identity token are both derived from it with the server's key, so a return that this browser did not start, or an identity token made
 * for another sign-in, is refused.
 *
 * <p>An address with an active student account is signed in as that account. An address with none is not given one here: the page is
 * handed a signed, ten-minute token that says only "Google proved this address and gave this name", and the account is created when the
 * student agrees to the consent statement ({@code complete}). An administrator never signs in this way. Every refusal is the same
 * {@code failed}, with no reason, except an account whose own deletion is waiting, which is told so as password sign-in tells it.
 *
 * <p>The session token reaches the page in the address's fragment, which a browser never sends to a server, and the page removes it at
 * once (tokens are never in cookies, Decision 39). Only the email address and the name are read from Google; the name is shown inside
 * the platform and never sent to the model.
 */
@RestController
public class GoogleSignInController {

    static final String COOKIE = "tunzacv_google";
    static final String PATH = "/api/auth/google";
    static final Duration STEP = Duration.ofMinutes(10);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GoogleIdentity google;
    private final AccountProperties account;
    private final UserRepository users;
    private final TokenService tokens;
    private final SecretKey key;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    private final Clock clock;

    public GoogleSignInController(GoogleIdentity google, AccountProperties account, UserRepository users, TokenService tokens,
            SecretKey tokenSigningKey, JsonMapper json, TransactionTemplate tx, Clock clock) {
        this.google = google;
        this.account = account;
        this.users = users;
        this.tokens = tokens;
        this.key = tokenSigningKey;
        this.json = json;
        this.tx = tx;
        this.clock = clock;
    }

    /** Which ways of signing in the pages may offer besides a password: Google only when its client is configured. */
    @GetMapping("/api/auth/providers")
    public Map<String, Boolean> providers() {
        return Map.of("google", google.offered());
    }

    /** The callback's address as Google holds it, character for character: the base address and the path, no trailing slash. */
    String redirectUri() {
        return account.baseUrl() + PATH + "/callback";
    }

    @GetMapping(PATH + "/start")
    public ResponseEntity<Void> start() {
        if (!google.offered()) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String target = google.authorisationAddress(redirectUri(), sign("google-state", value), sign("google-nonce", value));
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.SET_COOKIE, cookie(value, STEP).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store").location(URI.create(target)).build();
    }

    @GetMapping(PATH + "/callback")
    public ResponseEntity<Void> callback(@RequestParam(name = "code", required = false) String code,
            @RequestParam(name = "state", required = false) String state,
            @CookieValue(name = COOKIE, required = false) String value) {
        if (!google.offered() || value == null || value.isBlank() || state == null || code == null
                || !same(sign("google-state", value), state)) {
            return back("/sign-in", Map.of("google", "failed"));
        }
        Optional<GoogleIdentity.Person> proved = google.exchange(code, redirectUri(), sign("google-nonce", value));
        if (proved.isEmpty()) {
            return back("/sign-in", Map.of("google", "failed"));
        }
        GoogleIdentity.Person person = proved.get();
        String address = User.normaliseEmail(person.email());
        Optional<User> existing = users.findByEmail(address);
        if (existing.isEmpty()) {
            // no account is made before the student agrees to the consent statement (rule G7)
            Map<String, String> parts = new LinkedHashMap<>();
            parts.put("google", "new");
            parts.put("pending", pending(address, person.name()));
            parts.put("email", address);
            parts.put("name", person.name());
            return back("/create-account", parts);
        }
        return back("/sign-in", signedIn(existing.get()));
    }

    /** @param pending the token the callback handed the page; @param consentAccepted the box on the page */
    public record Complete(String pending, Boolean consentAccepted) {
    }

    /** "Create my account" after a first Google sign-in: the account is created now, with the consent, and signed in (rule G7). */
    @PostMapping(PATH + "/complete")
    public AuthController.SignInResponse complete(@RequestBody Complete body) {
        if (body == null || !Boolean.TRUE.equals(body.consentAccepted())) {
            throw new FieldRejectedException("consentAccepted", "must be accepted");
        }
        String[] proved = google.offered() ? readPending(body.pending()) : null;
        if (proved == null) {
            throw new InvalidCredentialsException();
        }
        // Decision 153: with sign-up paused, a first Google sign-in creates nothing; an address that already has an account is unaffected
        User user = tx.execute(status -> users.findByEmail(proved[0]).orElseGet(() -> {
            if (!Boolean.TRUE.equals(account.signUpOpen())) {
                throw new com.careerguidance.backend.account.SignUpPausedException();
            }
            return users.save(User.newStudent(proved[0], proved[1], clock.instant()));
        }));
        if (user.getRole() != Role.STUDENT || !user.isActive() || user.isLocked()) {
            throw new InvalidCredentialsException();
        }
        TokenService.IssuedToken token = tokens.issue(user, false);
        return new AuthController.SignInResponse(token.value(), "Bearer", token.expiresAt().toString(), user.getRole().name());
    }

    /** What the sign-in page is told about an address that has an account. */
    private Map<String, String> signedIn(User user) {
        if (user.getRole() != Role.STUDENT || !user.isActive()) {
            return Map.of("google", "failed");
        }
        if (user.isLocked()) {
            return Map.of("google", "scheduled");
        }
        TokenService.IssuedToken token = tokens.issue(user, false);
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("google", "ok");
        parts.put("token", token.value());
        parts.put("expiresAt", token.expiresAt().toString());
        parts.put("role", user.getRole().name());
        return parts;
    }

    /** Back to a page of the platform, with what it needs in the fragment; the cookie has done its work and is cleared. */
    private ResponseEntity<Void> back(String page, Map<String, String> fragment) {
        StringBuilder target = new StringBuilder(account.baseUrl()).append(page).append('#');
        fragment.forEach((name, value) -> target.append(target.charAt(target.length() - 1) == '#' ? "" : "&").append(name).append('=')
                .append(URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20")));
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store").header("Referrer-Policy", "no-referrer")
                .location(URI.create(target.toString())).build();
    }

    private ResponseCookie cookie(String value, Duration life) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(account.baseUrl().startsWith("https://")).sameSite("Lax")
                .path(PATH).maxAge(life).build();
    }

    /** "Google proved this address and gave this name", for ten minutes: the two as JSON, then the server's signature over them. */
    String pending(String address, String name) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("e", address);
        claims.put("n", name == null ? "" : name);
        claims.put("x", clock.instant().plus(STEP).getEpochSecond());
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(json.writeValueAsBytes(claims));
        return payload + "." + sign("google-pending", payload);
    }

    /** The address and name a pending token proves, or null when it is not ours, is malformed or has expired. */
    @SuppressWarnings("unchecked")
    String[] readPending(String token) {
        if (token == null || token.length() > 2000) {
            return null;
        }
        int dot = token.lastIndexOf('.');
        if (dot <= 0 || !same(sign("google-pending", token.substring(0, dot)), token.substring(dot + 1))) {
            return null;
        }
        try {
            Map<String, Object> claims = json.readValue(Base64.getUrlDecoder().decode(token.substring(0, dot)), Map.class);
            long expires = ((Number) claims.get("x")).longValue();
            if (!Instant.ofEpochSecond(expires).isAfter(clock.instant())) {
                return null;
            }
            return new String[] {String.valueOf(claims.get("e")), String.valueOf(claims.get("n"))};
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Base64url HMAC-SHA-256 under the server's signing key, with a label so one use can never stand in for another. */
    String sign(String label, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal((label + "\n" + value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA-256 is required by every Java platform", e);
        }
    }

    private static boolean same(String expected, String given) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }
}
