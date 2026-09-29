package com.careerguidance.backend.user;

import java.time.Instant;
import java.util.Locale;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * An account, for either actor (Figure 4.8 {@code users}, as amended by Decision 41).
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long id;

    @Column(nullable = false, length = 254)
    private String email;

    /** Null until the first password is set through an emailed link (FR-12). */
    @Column(name = "password_hash")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(nullable = false)
    private boolean active = true;

    /** Carried in every token; a token with an older version is rejected (FR-01 rule 5). */
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    /** When the student accepted the consent statement (DR-06); null for administrators. */
    @Column(name = "consented_at")
    private Instant consentedAt;

    protected User() {
        // for JPA
    }

    private User(String email, Role role) {
        this.email = normaliseEmail(email);
        this.role = role;
    }

    /** A student created by self-registration: no password yet, consent recorded (FR-12 rule 2). */
    public static User newStudent(String email, Instant consentedAt) {
        User user = new User(email, Role.STUDENT);
        user.consentedAt = consentedAt;
        return user;
    }

    /** The first administrator, created at start-up (FR-01 rule 9). */
    public static User newAdministrator(String email, String passwordHash) {
        User user = new User(email, Role.ADMINISTRATOR);
        user.passwordHash = passwordHash;
        return user;
    }

    /**
     * Addresses are compared case-insensitively and without surrounding spaces (FR-01 inputs).
     * The database enforces the lower-case form, so every lookup must normalise the same way.
     */
    public static String normaliseEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    /** Sets a new password and ends every session issued before it (FR-11 rule 7). */
    public void changePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
        this.tokenVersion++;
    }

    /** FR-09: withdraws access and keeps every record. Sign-in and any token already issued stop working at once. */
    public void deactivate() {
        this.active = false;
    }

    /** FR-09 (Decision 54): restores access. The old password works again; nothing is sent. */
    public void reactivate() {
        this.active = true;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public Role getRole() {
        return role;
    }

    public boolean isActive() {
        return active;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public Instant getConsentedAt() {
        return consentedAt;
    }
}
