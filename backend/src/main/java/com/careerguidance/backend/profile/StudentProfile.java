package com.careerguidance.backend.profile;

import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Three of the four attribute groups of FR-02, each held as a jsonb list (Figure 4.8 {@code student_profiles}). The fourth, the
 * student's skills, is kept in one place, the record's skill entries (Decision 136; V30), and read through
 * {@link StudentProfileRepository#skillsOf}.
 * The profile is created on the student's first save, not at registration (G-f point 5). The fourth group,
 * {@code personal_constraints}, holds route-preference ids, not text (Decision 46; V5 migration).
 */
@Entity
@Table(name = "student_profiles")
public class StudentProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "student_profile_id")
    private Long id;

    /** The owning account. Held as the key, not an association: the profile never needs the account's fields. */
    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> interests = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "course_history", nullable = false)
    private CourseHistory courseHistory = CourseHistory.empty();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "personal_constraints", nullable = false)
    private List<String> personalConstraints = new ArrayList<>();

    /** The student's own words about what they enjoy, or null. Kept only if the student saves it (Decision 73; V9). */
    @Column(name = "aspiration")
    private String aspiration;

    protected StudentProfile() {
        // for JPA
    }

    public StudentProfile(Long userId) {
        this.userId = userId;
    }

    /** Replaces the three groups kept here at once; a partial profile is allowed (FR-02 rules). Skills are the record's. */
    public void replaceWith(List<String> interests, CourseHistory courseHistory, List<String> personalConstraints) {
        this.interests = new ArrayList<>(interests);
        this.courseHistory = courseHistory;
        this.personalConstraints = new ArrayList<>(personalConstraints);
    }

    /** Sets the note; a blank one removes it. */
    public void setAspiration(String aspiration) {
        this.aspiration = aspiration == null || aspiration.isBlank() ? null : aspiration.strip();
    }

    public String getAspiration() {
        return aspiration;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public List<String> getInterests() {
        return List.copyOf(interests);
    }

    public CourseHistory getCourseHistory() {
        return courseHistory;
    }

    public List<String> getPersonalConstraints() {
        return List.copyOf(personalConstraints);
    }
}
