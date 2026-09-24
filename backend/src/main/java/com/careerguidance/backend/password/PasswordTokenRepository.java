package com.careerguidance.backend.password;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordTokenRepository extends JpaRepository<PasswordToken, Long> {

    Optional<PasswordToken> findByTokenHash(String tokenHash);

    /** FR-11 rule 9(a): messages for one account in the window. */
    long countByUserIdAndCreatedAtAfter(Long userId, Instant after);

    /** FR-11 rule 9(b): messages for the whole platform in the window. */
    long countByCreatedAtAfter(Instant after);

    /**
     * Single use (FR-11 rule 7): marks the token used only if nobody has yet. Of two simultaneous
     * submissions, the second waits on the row lock, then finds {@code used_at} set and changes nothing.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PasswordToken t set t.usedAt = :now where t.id = :id and t.usedAt is null")
    int markUsedIfUnused(@Param("id") Long id, @Param("now") Instant now);

    /** Only the latest link works (rule 5), and a set password retires every other link (rule 7). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PasswordToken t set t.usedAt = :now where t.userId = :userId and t.usedAt is null")
    int markAllUnusedAsUsed(@Param("userId") Long userId, @Param("now") Instant now);
}
