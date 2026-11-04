package com.careerguidance.backend.user;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Expects an address already passed through {@link User#normaliseEmail(String)}. */
    Optional<User> findByEmail(String email);

    boolean existsByRole(Role role);

    long countByRole(Role role);

    /** The accounts whose own deletion is not waiting (FR-14 rule 3: a locked account is left out of every list). */
    java.util.List<User> findByDeletionDueAtIsNull(org.springframework.data.domain.Pageable page);

    /**
     * FR-10: one statement removes every account of the role, and the database's own {@code ON DELETE CASCADE}
     * removes everything that belongs to them (profile, links, conversations, messages, and any table added later
     * for a student's data). Returns how many accounts went, so the caller can refuse and roll back if it was not
     * the number the administrator was shown.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from User u where u.role = :role")
    int deleteAllByRole(@Param("role") Role role);
}
