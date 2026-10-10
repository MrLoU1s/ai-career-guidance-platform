package com.careerguidance.backend.cvreview;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

/** A student's own reviews only: every read names the owner, so another student's review is never found (NFR-05). */
interface CvReviewRepository extends JpaRepository<CvReview, Long> {

    List<CvReview> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    Optional<CvReview> findByIdAndUserId(Long id, Long userId);
}
