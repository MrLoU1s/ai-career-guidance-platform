package com.careerguidance.backend.recommendation;

import java.util.List;

/**
 * What a student is shown (FR-04 output; Figure 4.12; Decision 94): the careers in rank order, each with its record fields, any route
 * notes and the student's own mark on it; the "something different" career, if there is one; the careers the student set aside as
 * "Not for me", so they can bring one back; whether the student can mark careers at all (their memory is on); and, since Decision
 * 102(d) (N-1), when the list was made from only part of what it reads, one line saying what would make it better ({@code improve},
 * null otherwise). There is
 * deliberately no field for a similarity, score, percentage, label, version or count of anything: the scores are stored for evaluation
 * and omitted from every response (FR-04 Not output; G-a acceptance test 3). The explanation of a career is asked for on a tap, apart.
 * A test asserts these records' exact sets of fields.
 */
public record RecommendationView(List<Result> results, Result different, List<SetAside> setAside, boolean marking, String improve) {

    /** A list with nothing beyond its careers: the sealed method's, and the list close to the student's note (Decision 73). */
    public RecommendationView(List<Result> results) {
        this(results, null, List.of(), false, null);
    }

    /** The fused method's list, which says nothing about what would improve it. */
    public RecommendationView(List<Result> results, Result different, List<SetAside> setAside, boolean marking) {
        this(results, different, setAside, marking, null);
    }

    /**
     * One career, as the card shows it. {@code requiredSkills} is the dataset's list, split on its own separator;
     * {@code entryRoutes} is the recorded text exactly as it is (it is prose, and splitting it would rewrite a
     * sourced field); {@code routeNotes} is always present and empty when there are none; {@code mark} is
     * {@code "interested"} when the student marked the career so, and null otherwise. {@code knowledge}, {@code tools} and
     * {@code activities} are the career's distinctive knowledge areas, tools and technology and work activities from its O*NET
     * occupation (Decision 98, D2), each the dataset's list, empty when it has none. {@code reasons} (Decision 142) names the kinds of
     * work the career shares with what the student said they want, by the scorer's own rule, as labels and never numbers; empty under
     * the sealed and fused methods and when the student has said nothing about the work they want.
     */
    public record Result(int rank, String careerId, String title, String industry, String description,
            List<String> requiredSkills, String entryRoutes, List<String> routeNotes, String mark, List<String> knowledge,
            List<String> tools, List<String> activities, List<String> reasons) {

        public Result(int rank, String careerId, String title, String industry, String description, List<String> requiredSkills,
                String entryRoutes, List<String> routeNotes, String mark, List<String> knowledge, List<String> tools,
                List<String> activities) {
            this(rank, careerId, title, industry, description, requiredSkills, entryRoutes, routeNotes, mark, knowledge, tools,
                    activities, List.of());
        }

        public Result(int rank, String careerId, String title, String industry, String description, List<String> requiredSkills,
                String entryRoutes, List<String> routeNotes, String mark) {
            this(rank, careerId, title, industry, description, requiredSkills, entryRoutes, routeNotes, mark, List.of(), List.of(),
                    List.of(), List.of());
        }

        public Result(int rank, String careerId, String title, String industry, String description, List<String> requiredSkills,
                String entryRoutes, List<String> routeNotes) {
            this(rank, careerId, title, industry, description, requiredSkills, entryRoutes, routeNotes, null);
        }
    }

    /** A career the student marked "Not for me", by its title, so it can be brought back. */
    public record SetAside(String careerId, String title) {
    }
}
