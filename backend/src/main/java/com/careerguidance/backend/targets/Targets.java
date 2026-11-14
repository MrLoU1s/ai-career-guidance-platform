package com.careerguidance.backend.targets;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.cvcoaching.CoachingSteps;
import com.careerguidance.backend.interview.InterviewPlanner;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.recommendation.RecommenderRules;

/**
 * The one resolver of a {@link Target} (Decision 149): a catalogue career from {@code career_records}, a direction profile from
 * {@code direction_profiles}, into the shapes CV coaching ({@link CoachingSteps.Career}) and interview practice
 * ({@link InterviewPlanner.Career}) already read, so neither flow knows which it was given beyond the model-written flag. A job
 * description is not resolved here: each flow opens the student's own through {@code JobDescriptions}, which checks it is theirs.
 *
 * <p>A direction's KeSCO code, which picks practice's formats ({@code InterviewFormats.fieldOf}), is a representative nearest
 * career's: the first of its nearest careers whose field is the profile's field (the one most of them share, Decision 147), or the
 * first nearest career when none has a field. The model never names a nearest career or a field.
 */
public class Targets {

    /**
     * A resolved target.
     *
     * @param careerId the catalogue career's id; null for a direction
     * @param directionProfileId the profile's number; null for a catalogue career
     * @param kescoCode the career's code, or a direction's representative nearest career's; null when there is none
     * @param field the field of {@code datasets/field-strands.json}; null when none applies
     */
    public record Resolved(Target target, String careerId, Long directionProfileId, String title, String kescoCode,
            String description, List<String> skills, List<String> knowledge, List<String> tools, List<String> activities,
            String field, List<String> nearest) {

        public Target.Kind kind() {
            return target.kind();
        }

        /** Whether the career data was written by the model (a direction) rather than checked by the platform. */
        public boolean modelWritten() {
            return target.kind() == Target.Kind.DIRECTION;
        }

        public CoachingSteps.Career coachingCareer() {
            return new CoachingSteps.Career(careerId, title, skills, knowledge, tools, activities, modelWritten());
        }

        public InterviewPlanner.Career interviewCareer() {
            return new InterviewPlanner.Career(careerId, title, kescoCode, description, skills, knowledge, tools, activities,
                    modelWritten());
        }

        /**
         * The target as a prompt block for a CV line's rewrite or the profile statement's suggestion: the career's title and data,
         * and for a direction the plain statement that the model wrote it.
         */
        public String promptBlock() {
            StringBuilder b = new StringBuilder("[target]\nThe career this CV is aimed at: ").append(title);
            if (modelWritten()) {
                b.append(" (outside the platform's catalogue; this profile was written by a language model, not checked)");
            }
            b.append("\nSkills: ").append(String.join("; ", skills)).append("\nKnowledge areas: ")
                    .append(String.join("; ", knowledge)).append("\nTools and technology: ").append(String.join("; ", tools))
                    .append("\n[/target]\n");
            return b.toString();
        }
    }

    private final JdbcTemplate jdbc;
    private final DirectionProfiles profiles;
    private final RecommenderRules careerRules;
    private final CareerPictures careerPictures;

    public Targets(JdbcTemplate jdbc, DirectionProfiles profiles, RecommenderRules careerRules, CareerPictures careerPictures) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.careerRules = careerRules;
        this.careerPictures = careerPictures;
    }

    /** The career or direction a target names; empty for a career that is not active, a profile that is gone, or a job description. */
    public Optional<Resolved> resolve(Target target) {
        if (target == null) {
            return Optional.empty();
        }
        return switch (target.kind()) {
            case CAREER -> career(target);
            case DIRECTION -> profiles.get(target.number()).map(p -> direction(target, p));
            case JOB -> Optional.empty();
        };
    }

    /** The title a target names, for a list or a version: a career's even when it was retired, a profile's while it is kept. */
    public Optional<String> title(Target target) {
        if (target == null) {
            return Optional.empty();
        }
        return switch (target.kind()) {
            case CAREER -> jdbc.queryForList("SELECT title FROM career_records WHERE career_id = ?", String.class, target.id()).stream()
                    .findFirst();
            case DIRECTION -> jdbc.queryForList("SELECT title FROM direction_profiles WHERE direction_profile_id = ?", String.class,
                    target.number()).stream().findFirst();
            case JOB -> Optional.empty();
        };
    }

    private Optional<Resolved> career(Target target) {
        return jdbc.query("SELECT career_id, title, kesco_code, description, required_skills, knowledge, tools, activities "
                + "FROM career_records WHERE career_id = ? AND status = 'active'", (rs, i) -> new Resolved(target, rs.getString(1),
                        null, rs.getString(2), rs.getString(3), rs.getString(4), split(rs.getString(5)), split(rs.getString(6)),
                        split(rs.getString(7)), split(rs.getString(8)),
                        careerPictures == null ? null : careerPictures.fields().get(rs.getString(1)), List.of()), target.id())
                .stream().findFirst();
    }

    private Resolved direction(Target target, DirectionProfiles.Profile p) {
        List<DirectionProfiles.Example> nearest = profiles.nearestOf(p);
        String code = representativeCode(p.field(), nearest, careerPictures == null ? java.util.Map.of() : careerPictures.fields());
        return new Resolved(target, null, p.id(), p.title(), code, p.description(), p.skills(), p.knowledge(), p.tools(),
                p.activities(), p.field(), p.nearest());
    }

    /** The code of the first nearest career in the profile's field, else of the first nearest career; null when it has none. */
    static String representativeCode(String field, List<DirectionProfiles.Example> nearest, java.util.Map<String, String> fields) {
        if (field != null) {
            for (DirectionProfiles.Example e : nearest) {
                if (field.equals(fields.get(e.careerId())) && e.kescoCode() != null) {
                    return e.kescoCode();
                }
            }
        }
        return nearest.stream().map(DirectionProfiles.Example::kescoCode).filter(c -> c != null && !c.isBlank()).findFirst()
                .orElse(null);
    }

    private List<String> split(String value) {
        return value == null ? List.of() : Arrays.stream(value.split(Pattern.quote(careerRules.skillSeparator()), -1))
                .map(String::strip).filter(s -> !s.isEmpty()).toList();
    }
}
