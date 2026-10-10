package com.careerguidance.backend.cvreview;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.cvreview.CvFeedback.Stored;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One CV review (Figure 4.8's {@code cv_reviews}; G-b, G-h). It holds the extracted text, never the file. */
@Entity
@Table(name = "cv_reviews")
public class CvReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "cv_review_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "career_id")
    private String careerId;

    @Column(name = "submitted_cv", nullable = false, columnDefinition = "text")
    private String submittedCv;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "structured_feedback", nullable = false)
    private Stored structuredFeedback;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Grounding grounding;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CvReview() {
        // for JPA
    }

    CvReview(Long userId, String careerId, String submittedCv, Stored structuredFeedback, Grounding grounding,
            Instant createdAt) {
        this.userId = userId;
        this.careerId = careerId;
        this.submittedCv = submittedCv;
        this.structuredFeedback = structuredFeedback;
        this.grounding = grounding;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getCareerId() {
        return careerId;
    }

    public String getSubmittedCv() {
        return submittedCv;
    }

    public Stored getStructuredFeedback() {
        return structuredFeedback;
    }

    public Grounding getGrounding() {
        return grounding;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
