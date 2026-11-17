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

    /**
     * Which consent statement the student agreed to (v2 plan 6.3). A student below {@link #CONSENT_VERSION} is asked again before
     * anything of theirs is sent to the hosted model.
     */
    @Column(name = "consent_version", nullable = false)
    private int consentVersion;

    /**
     * When the student's own deletion of this account is due (FR-14; Decision 112(a)); null unless they asked for it. While it is set
     * the account is locked: no token works, sign-in only restores it, no model call or background work is made for it, and it is left
     * out of the administrator's list. The daily job deletes it once this time has passed.
     */
    @Column(name = "deletion_due_at")
    private Instant deletionDueAt;

    /** The name the student gave, shown only inside the app and never sent to the language model (Decision 132); null until they give one. */
    @Column(name = "display_name", length = 80)
    private String displayName;

    /** How the app addresses the student (Decision 132). */
    @Enumerated(EnumType.STRING)
    @Column(name = "address_as", nullable = false, length = 12)
    private AddressAs addressAs = AddressAs.FIRST_NAME;

    /**
     * The current consent statement: 1 was version 1's (a model on the same server), 2 is version 2's (Decision 90), 3 adds memory
     * version 2 (Decision 93(h)), 4 the interest check written by the model and the facets kept from it (Decision 95(g)), 5 the
     * adaptive interest check and the stored picture of the work the student wants (Decision 102(m), item 6C.6), 6 the record and the
     * CV versions made from it (FR-13), 7 a student's own deletion of their account and the 30 days backups keep data (Decision
     * 112(b)), 8 that deleting an account is done in Settings, reached from the Profile, not on the Profile itself (Decision 128), 9 a name, and how to address the student, kept and shown only in the app, never sent to the model (Decision 132), 10 Google sign-in as a party, codes by email in place of links, skills kept once in the record with a place and a project's link, a story's state, and the model titling a conversation (Decision 135), 11 the interest check's later questions written by the model from the student's picture and their answers to the check (Decision 151), 12 the token counts kept for each account and day and shown to the administrator with the address, what the administrator's pages show and do not, and the student's own download of their data (Decision 154). Raised in the same change as the statement's text, so an older account is asked again.
     */
    public static final int CONSENT_VERSION = 12;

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
        user.consentVersion = CONSENT_VERSION;
        return user;
    }

    /**
     * A student who created their own account (Decision 134): the address was proved by a code or by Google, the name is the one they
     * typed or Google gave (shown only inside the platform, never sent to the model), and consent is recorded. No password yet.
     */
    public static User newStudent(String email, String name, Instant consentedAt) {
        User user = newStudent(email, consentedAt);
        String trimmed = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        user.displayName = trimmed.isEmpty() ? null : trimmed.length() > 80 ? trimmed.substring(0, 80).strip() : trimmed;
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

    /** "Sign out of all devices" (Decision 100(b)): every token issued so far, this device's too, stops working at once. */
    public void endAllSessions() {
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

    /**
     * FR-14: the student asked for their account to be deleted at {@code due}. Every session ends at once, this device's too, and the
     * account is locked until it is restored or deleted.
     */
    public void scheduleDeletion(Instant due) {
        this.deletionDueAt = due;
        this.tokenVersion++;
    }

    /** FR-14 rule 4: the student signed in before the date and restored the account; nothing was removed. */
    public void restore() {
        this.deletionDueAt = null;
    }

    /** Whether the student's own deletion is waiting (FR-14). */
    public boolean isLocked() {
        return deletionDueAt != null;
    }

    public Instant getDeletionDueAt() {
        return deletionDueAt;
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

    public int getConsentVersion() {
        return consentVersion;
    }

    /** The student agreed to the current statement at {@code when}. */
    public void acceptCurrentConsent(Instant when) {
        this.consentedAt = when;
        this.consentVersion = CONSENT_VERSION;
    }

    /** How the app addresses a student: by the first word of their name, by the whole name, or not by name (Decision 132). */
    public enum AddressAs {
        FIRST_NAME, FULL_NAME, NONE
    }

    /** The student changed their name and how they are addressed; a blank name clears it. */
    public void updateDisplay(String name, AddressAs addressAs) {
        String trimmed = name == null ? "" : name.strip().replaceAll("\s+", " ");
        this.displayName = trimmed.isEmpty() ? null : trimmed;
        this.addressAs = addressAs == null ? AddressAs.FIRST_NAME : addressAs;
    }

    public String getDisplayName() {
        return displayName;
    }

    public AddressAs getAddressAs() {
        return addressAs;
    }

    public Instant getConsentedAt() {
        return consentedAt;
    }
}
