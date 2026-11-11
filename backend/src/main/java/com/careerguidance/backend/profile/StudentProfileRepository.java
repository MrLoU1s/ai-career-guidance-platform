package com.careerguidance.backend.profile;

import java.util.Optional;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StudentProfileRepository extends JpaRepository<StudentProfile, Long> {

    Optional<StudentProfile> findByUserId(Long userId);

    /**
     * The student's skills (Decision 136): kept in one place, the record's skill entries, oldest first. Everything that used to read the
     * profile's own list reads this: the profile's chips, the ranking (FR-04), "What it would take" and CV coaching.
     */
    @Query(value = "SELECT title FROM record_entries WHERE user_id = :userId AND kind = 'skill' ORDER BY created_at, record_entry_id",
            nativeQuery = true)
    List<String> skillsOf(@Param("userId") Long userId);
}
