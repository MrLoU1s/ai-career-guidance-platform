package com.careerguidance.backend.auth;

import java.util.Optional;

/**
 * What the platform asks of Google, behind one interface so that no test calls Google (AGENTS.md §8; Decision 134, rule G10): given
 * the code Google returned a sign-in with, who signed in.
 *
 * <p>An implementation must return someone only when every check on Google's identity token passed: its signature by Google's own
 * published keys, its issuer, that it was made for this client, that it has not expired, that it carries the {@code nonce} this sign-in
 * was started with, and that Google says the email address is verified. Anything else is empty, with no reason given to the caller.
 *
 * <p>Only the email address and the name are read (rule G5). Google's identifier for the person, their picture and their locale are
 * never returned, so nothing can store them.
 */
public interface GoogleIdentity {

    /** Who signed in: the verified email address and the name Google gave, which may be empty. */
    record Person(String email, String name) {
    }

    /** Whether Google sign-in is offered: both the client's id and its secret are configured. */
    boolean offered();

    /** Google's address to send the browser to, for this sign-in's {@code state} and {@code nonce}. */
    String authorisationAddress(String redirectUri, String state, String nonce);

    /**
     * @param code the one-time code Google returned to the callback
     * @param redirectUri the callback's own address, exactly as it was sent to Google
     * @param nonce the value this sign-in was started with, which the identity token must carry
     */
    Optional<Person> exchange(String code, String redirectUri, String nonce);
}
