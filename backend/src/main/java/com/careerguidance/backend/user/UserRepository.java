package com.careerguidance.backend.user;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Expects an address already passed through {@link User#normaliseEmail(String)}. */
    Optional<User> findByEmail(String email);

    boolean existsByRole(Role role);
}
