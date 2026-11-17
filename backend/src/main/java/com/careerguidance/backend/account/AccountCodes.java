package com.careerguidance.backend.account;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.SecretKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The six-digit codes that prove an email address (Decision 134; sprint-8e-specification.md, FR-12 rules 3 to 6): one for creating an
 * account, one for choosing a new password. A code is six digits from a secure generator, works once and for ten minutes, is stored only
 * as a keyed hash beside a keyed hash of its address, and is cancelled by a newer code or by five wrong tries.
 *
 * <p>Sending is limited, each limit refusing in silence so that a request never says what happened: one code a minute and five an hour
 * for an address, twenty an hour from one network, and the platform's daily limit on account messages. Wrong tries from one network
 * are limited too, and that one is said (the caller is told how long to wait), as sign-in's is. The two per-network limits are kept in
 * memory, like sign-in's (one backend instance; Decision 64(e)); the per-address ones are counted from the table.
 *
 * <p>Nothing here logs an address or a code.
 */
@Service
public class AccountCodes {

    public enum Purpose {
        REGISTER, RESET;

        String stored() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(AccountCodes.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofHours(24);
    /** The most networks remembered: far above any real use, so it only bounds memory. */
    private static final int MAX_ORIGINS = 20_000;

    private final JdbcTemplate jdbc;
    private final SecretKey key;
    private final AccountProperties properties;
    private final Clock clock;
    private final Map<String, Deque<Instant>> sentFrom = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> failedFrom = new ConcurrentHashMap<>();

    public AccountCodes(JdbcTemplate jdbc, SecretKey tokenSigningKey, AccountProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.key = tokenSigningKey;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * A new code for the address, which cancels any earlier one for the same purpose; empty when a limit refuses it, in which case
     * nothing is stored and nothing must be sent. The caller sends the code and never stores or logs it.
     */
    public Optional<String> issue(String address, Purpose purpose, String origin) {
        Instant now = clock.instant();
        String addressHash = hash("address", address);
        if (limited(addressHash, origin, now)) {
            return Optional.empty();
        }
        jdbc.update("DELETE FROM account_codes WHERE created_at < ?", Timestamp.from(now.minus(DAY)));
        jdbc.update("UPDATE account_codes SET used_at = ? WHERE address_hash = ? AND purpose = ? AND used_at IS NULL",
                Timestamp.from(now), addressHash, purpose.stored());
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        jdbc.update("INSERT INTO account_codes (address_hash, purpose, code_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)",
                addressHash, purpose.stored(), codeHash(purpose, address, code), Timestamp.from(now),
                Timestamp.from(now.plus(properties.codeLifetime())));
        remember(sentFrom, origin, now);
        return Optional.of(code);
    }

    /** Whether any limit on sending refuses this one. The network's is checked first, so a flood from one place costs no query. */
    private boolean limited(String addressHash, String origin, Instant now) {
        if (count(sentFrom, origin, now.minus(HOUR)) >= properties.codesPerOriginPerHour()) {
            return true;
        }
        Integer lastMinute = jdbc.queryForObject("SELECT count(*) FROM account_codes WHERE address_hash = ? AND created_at > ?",
                Integer.class, addressHash, Timestamp.from(now.minus(properties.codeResendWait())));
        Integer lastHour = jdbc.queryForObject("SELECT count(*) FROM account_codes WHERE address_hash = ? AND created_at > ?",
                Integer.class, addressHash, Timestamp.from(now.minus(HOUR)));
        if ((lastMinute != null && lastMinute > 0) || (lastHour != null && lastHour >= properties.codesPerAddressPerHour())) {
            return true;
        }
        return dailyLimitReached(now);
    }

    /** How many account messages were sent in the last day, for the administrator's numbers for today (Decision 154). */
    public int sentInLastDay(Instant now) {
        Integer today = jdbc.queryForObject("SELECT count(*) FROM account_codes WHERE created_at > ?", Integer.class,
                Timestamp.from(now.minus(DAY)));
        return today == null ? 0 : today;
    }

    /** The platform's daily limit on account messages, kept below the relay's daily quota; every code counts. */
    boolean dailyLimitReached(Instant now) {
        Integer today = jdbc.queryForObject("SELECT count(*) FROM account_codes WHERE created_at > ?", Integer.class,
                Timestamp.from(now.minus(DAY)));
        boolean reached = today != null && today >= properties.messagesPerDay();
        if (reached) {
            log.warn("The daily limit on account messages has been reached; a message was not sent.");
        }
        return reached;
    }

    /** How long this network must wait before another try at a code, or empty when it may try. */
    public Optional<Duration> waitFor(String origin) {
        Instant now = clock.instant();
        Deque<Instant> failures = failedFrom.get(origin);
        if (failures == null) {
            return Optional.empty();
        }
        synchronized (failures) {
            drop(failures, now.minus(properties.codeTriesWindow()));
            if (failures.size() < properties.codeTriesPerOrigin()) {
                return Optional.empty();
            }
            Instant until = failures.peekLast().plus(properties.codeTriesWait());
            return until.isAfter(now) ? Optional.of(Duration.between(now, until)) : Optional.empty();
        }
    }

    /**
     * Whether {@code code} is the address's current code for the purpose. A right code is used up by this call; a wrong one counts
     * against the code, and the fifth cancels it. Unknown, expired, used, cancelled and wrong are one answer: false.
     */
    public boolean verify(String address, Purpose purpose, String code, String origin) {
        Instant now = clock.instant();
        String addressHash = hash("address", address);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT account_code_id, code_hash, attempts FROM account_codes "
                + "WHERE address_hash = ? AND purpose = ? AND used_at IS NULL AND expires_at > ? ORDER BY created_at DESC, "
                + "account_code_id DESC LIMIT 1", addressHash, purpose.stored(), Timestamp.from(now));
        // a hash is always computed and compared, so an address with no code takes as long as one with a wrong code
        String given = codeHash(purpose, address, code == null ? "" : code.strip());
        String held = rows.isEmpty() ? hash("none", "none") : (String) rows.get(0).get("code_hash");
        boolean right = MessageDigest.isEqual(given.getBytes(StandardCharsets.US_ASCII), held.getBytes(StandardCharsets.US_ASCII));
        if (rows.isEmpty() || !right) {
            if (!rows.isEmpty()) {
                long id = ((Number) rows.get(0).get("account_code_id")).longValue();
                int attempts = ((Number) rows.get(0).get("attempts")).intValue() + 1;
                jdbc.update("UPDATE account_codes SET attempts = ?, used_at = CASE WHEN ? >= ? THEN ? ELSE used_at END "
                        + "WHERE account_code_id = ?", attempts, attempts, properties.codeTries(), Timestamp.from(now), id);
            }
            remember(failedFrom, origin, now);
            return false;
        }
        long id = ((Number) rows.get(0).get("account_code_id")).longValue();
        // used up only once: of two requests with the right code at the same moment, one finds it already used
        return jdbc.update("UPDATE account_codes SET used_at = ? WHERE account_code_id = ? AND used_at IS NULL", Timestamp.from(now),
                id) == 1;
    }

    /** Empties the table (FR-10's purge) and forgets the networks' counts. */
    public void forgetAll() {
        jdbc.update("DELETE FROM account_codes");
        sentFrom.clear();
        failedFrom.clear();
    }

    private String codeHash(Purpose purpose, String address, String code) {
        return hash("code", purpose.stored() + "\n" + address + "\n" + code);
    }

    /** Lower-case hex HMAC-SHA-256 under the server's signing key, with a label so the two uses can never collide. */
    private String hash(String label, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal((label + "\n" + value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA-256 is required by every Java platform", e);
        }
    }

    private static int count(Map<String, Deque<Instant>> times, String origin, Instant since) {
        Deque<Instant> found = times.get(origin);
        if (found == null) {
            return 0;
        }
        synchronized (found) {
            drop(found, since);
            return found.size();
        }
    }

    private static void remember(Map<String, Deque<Instant>> times, String origin, Instant now) {
        if (times.size() > MAX_ORIGINS) {
            times.clear();
        }
        Deque<Instant> found = times.computeIfAbsent(origin, o -> new ArrayDeque<>());
        synchronized (found) {
            found.addLast(now);
        }
    }

    private static void drop(Deque<Instant> times, Instant cutoff) {
        while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
            times.pollFirst();
        }
    }
}
