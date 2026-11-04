package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.picture.WorkKinds;

/**
 * The adaptive interest check's rules (Decision 102, R-5; v2 plan 6.20, items 6C.2 and 6C.4): plain arithmetic over the student's
 * picture, the career pictures and the answers so far, with no model and no network, so the same picture and the same answers always
 * give the same next question and the same say-back.
 *
 * <p><b>What an answer means.</b> Every question names the kinds of work it is about ({@link QuestionBank}): an activity's "I'd enjoy
 * it" is evidence for its kinds, "I'd rather not" evidence against them, "Not sure" none; a chosen choice of the opener or of a
 * scenario is evidence for that choice's kinds, and a choice not taken is no evidence of anything; an answer in the student's own
 * words counts by what the model read it as (a strong statement twice a mild one). A question's first kind counts fully, each other
 * kind by half.
 *
 * <p><b>The next question.</b> The check starts from the picture the student already has (their profile, kept lines, marks, memory),
 * adds the answers so far as mild entries, and scores every career with {@link PictureScorer}, set-aside careers out. The careers in
 * the lead, and a few outside it (the best placed of each KeSCO major group the lead does not reach, counted at a quarter), are the ones
 * the next question must tell apart: it is the activity not yet asked whose kinds spread those careers most. The opener comes first,
 * always. With nothing known yet every career counts alike.
 *
 * <p><b>When it stops.</b> After {@code maxQuestions}; or, from {@code minQuestions}, when the five leading careers have not changed for
 * {@code stableFor} answers or no activity is left: then, while the model may be asked, up to {@code maxScenarios} scenarios written by
 * the model contrast the closest careers, and the check stops when they are answered.
 */
public final class CheckEngine {

    /** The engine's settings, from {@code app.interest.check}. */
    public record Settings(int minQuestions, int maxQuestions, int maxScenarios, int lead, int outside, double outsideWeight,
            int stableFor, int maxLines) {

        public Settings {
            if (minQuestions < 2 || maxQuestions < minQuestions || maxQuestions > 24 || maxScenarios < 0 || lead < 2 || outside < 0
                    || outsideWeight < 0 || outsideWeight > 1 || stableFor < 1 || maxLines < 1 || maxLines > InterestFacets.MAX) {
                throw new IllegalStateException("app.interest.check: 2 to 24 questions with the minimum first, a lead of two or more,"
                        + " an outside weight from 0 to 1, and 1 to " + InterestFacets.MAX + " lines");
            }
        }
    }

    /** The careers the five leading are read from. */
    static final int TOP = 5;

    /** What kind of question an answer was to. */
    public enum Type {
        OPENER, ACTIVITY, SCENARIO
    }

    /** What the model read an answer in the student's own words as: one kind of work, wanted or not, and how strongly. */
    public record Read(String kind, Direction direction, Strength strength) {
    }

    /**
     * One answered question, checked. {@code answer} is an activity's {@code enjoy}, {@code unsure} or {@code avoid} (null if it was
     * answered only in words); {@code choice} the opener's or a scenario's chosen choice (null for "Not sure" or words alone);
     * {@code choiceKinds} each choice's kinds; {@code read} what the model read the student's own words as (empty for none).
     */
    public record Answered(Type type, String id, String answer, Integer choice, List<List<String>> choiceKinds, List<String> kinds,
            List<Read> read) {

        public Answered {
            choiceKinds = choiceKinds == null ? List.of() : List.copyOf(choiceKinds);
            kinds = kinds == null ? List.of() : List.copyOf(kinds);
            read = read == null ? List.of() : List.copyOf(read);
        }
    }

    /** One piece of evidence: a kind of work, signed (positive for wanted), at its weight. */
    record Evidence(String kind, double weight) {
    }

    /** What comes next. {@code activity} for {@code ASK}; {@code lead} the closest careers for {@code SCENARIO}. */
    public record Next(What what, QuestionBank.Activity activity, List<String> lead) {

        public enum What {
            OPENER, ASK, SCENARIO, STOP
        }

        static Next of(What what) {
            return new Next(what, null, List.of());
        }
    }

    /** A line the say-back offers: a kind of work, for or against, strong or mild, and the numbers of the answers it came from. */
    public record Line(String kind, Direction direction, Strength strength, List<Integer> from) {
    }

    private final WorkKinds kinds;
    private final QuestionBank bank;
    private final Settings settings;

    public CheckEngine(WorkKinds kinds, QuestionBank bank, Settings settings) {
        this.kinds = kinds;
        this.bank = bank;
        this.settings = settings;
    }

    public Settings settings() {
        return settings;
    }

    public QuestionBank bank() {
        return bank;
    }

    // ---- evidence ------------------------------------------------------------------------------------------------------------

    /** What one answer says, kind by kind; a "Not sure" says nothing. */
    static List<Evidence> evidence(Answered a) {
        List<Evidence> out = new ArrayList<>();
        if (a.type() == Type.ACTIVITY && a.answer() != null) {
            double sign = switch (a.answer()) {
                case "enjoy" -> 1;
                case "avoid" -> -1;
                default -> 0;
            };
            if (sign != 0) {
                for (int i = 0; i < a.kinds().size(); i++) {
                    out.add(new Evidence(a.kinds().get(i), sign * QuestionBank.weight(i)));
                }
            }
        }
        if (a.type() != Type.ACTIVITY && a.choice() != null && a.choice() >= 0 && a.choice() < a.choiceKinds().size()) {
            List<String> chosen = a.choiceKinds().get(a.choice());
            for (int i = 0; i < chosen.size(); i++) {
                out.add(new Evidence(chosen.get(i), QuestionBank.weight(i)));
            }
        }
        for (Read r : a.read()) {
            double w = r.strength() == Strength.STRONG ? 2 : 1;
            out.add(new Evidence(r.kind(), r.direction() == Direction.AGAINST ? -w : w));
        }
        return out;
    }

    /**
     * The student's weights with the answers added: each piece of evidence as a mild entry (half its weight), so one "I'd enjoy it"
     * counts as much as a mild line kept on the profile. Work wanted adds to the divisor, work avoided never does (Decision 103(e)).
     */
    PictureScorer.Weights weights(PictureScorer.Weights base, List<Answered> answers) {
        double[] net = base.net().clone();
        double wanted = base.wanted();
        for (Answered a : answers) {
            for (Evidence e : evidence(a)) {
                int i = kinds.indexOf(e.kind());
                if (i >= 0) {
                    net[i] += 0.5 * e.weight();
                    wanted += Math.max(0.5 * e.weight(), 0);
                }
            }
        }
        return new PictureScorer.Weights(net, wanted);
    }

    // ---- the next question -----------------------------------------------------------------------------------------------------

    /** The careers the next question must tell apart, each with how much it counts. */
    record Candidates(List<String> lead, List<String> outside) {
    }

    Candidates candidates(PictureScorer.Weights weights, Map<String, double[]> pictures, Map<String, String> majorGroup,
            Collection<String> setAside) {
        List<String> order = PictureScorer.rank(weights, pictures, Map.of(), setAside).stream().map(PictureScorer.Scored::careerId)
                .toList();
        if (!weights.any()) {
            return new Candidates(order, List.of());
        }
        List<String> lead = order.subList(0, Math.min(settings.lead(), order.size()));
        Set<String> groups = new HashSet<>();
        lead.forEach(c -> groups.add(majorGroup.getOrDefault(c, "")));
        List<String> outside = new ArrayList<>();
        for (String c : order.subList(lead.size(), order.size())) {
            if (outside.size() >= settings.outside()) {
                break;
            }
            if (groups.add(majorGroup.getOrDefault(c, ""))) {
                outside.add(c);
            }
        }
        return new Candidates(List.copyOf(lead), List.copyOf(outside));
    }

    /** How close a career is to a question's kinds: the mean of its values for them, the first counted fully and the rest by half. */
    double closeness(List<String> tags, double[] picture) {
        double total = 0;
        double sum = 0;
        for (int i = 0; i < tags.size(); i++) {
            double w = QuestionBank.weight(i);
            sum += w * picture[kinds.indexOf(tags.get(i))];
            total += w;
        }
        return sum / total;
    }

    /** How much a question's kinds spread the candidates: the weighted standard deviation of their closeness to it. */
    double separation(List<String> tags, Candidates candidates, Map<String, double[]> pictures) {
        double total = 0;
        double sum = 0;
        double squares = 0;
        for (int pass = 0; pass < 2; pass++) {
            List<String> group = pass == 0 ? candidates.lead() : candidates.outside();
            double w = pass == 0 ? 1 : settings.outsideWeight();
            for (String c : group) {
                double v = closeness(tags, pictures.get(c));
                total += w;
                sum += w * v;
                squares += w * v * v;
            }
        }
        if (total == 0) {
            return 0;
        }
        double mean = sum / total;
        return Math.sqrt(Math.max(squares / total - mean * mean, 0));
    }

    /** The five leading careers after the first {@code n} answers. */
    List<String> top(PictureScorer.Weights base, List<Answered> answers, int n, Map<String, double[]> pictures,
            Collection<String> setAside) {
        PictureScorer.Weights w = weights(base, answers.subList(0, n));
        return PictureScorer.rank(w, pictures, Map.of(), setAside).stream().limit(TOP).map(PictureScorer.Scored::careerId).toList();
    }

    /**
     * What follows these answers.
     *
     * @param base the student's weights from their picture before the check
     * @param scenarioAllowed whether the model may be asked for a scenario now
     */
    public Next next(PictureScorer.Weights base, List<Answered> answers, Map<String, double[]> pictures, Map<String, String> majorGroup,
            Collection<String> setAside, boolean scenarioAllowed) {
        if (answers.isEmpty()) {
            return Next.of(Next.What.OPENER);
        }
        int n = answers.size();
        if (n >= settings.maxQuestions()) {
            return Next.of(Next.What.STOP);
        }
        PictureScorer.Weights weights = weights(base, answers);
        Candidates candidates = candidates(weights, pictures, majorGroup, setAside);
        Set<String> asked = new HashSet<>();
        answers.forEach(a -> asked.add(a.id()));
        QuestionBank.Activity best = null;
        double bestSpread = -1;
        for (QuestionBank.Activity activity : bank.activities()) {
            if (asked.contains(activity.id())) {
                continue;
            }
            double s = separation(activity.kinds(), candidates, pictures);
            if (s > bestSpread + 1e-12) {
                bestSpread = s;
                best = activity;
            }
        }
        boolean settled = n >= settings.minQuestions() && (best == null || stable(base, answers, pictures, setAside));
        if (settled) {
            long scenarios = answers.stream().filter(a -> a.type() == Type.SCENARIO).count();
            if (scenarioAllowed && scenarios < settings.maxScenarios() && candidates.lead().size() >= 2) {
                return new Next(Next.What.SCENARIO, null, candidates.lead().subList(0, Math.min(4, candidates.lead().size())));
            }
            return Next.of(Next.What.STOP);
        }
        return best == null ? Next.of(Next.What.STOP) : new Next(Next.What.ASK, best, List.of());
    }

    /** True when the five leading careers have been the same for the last {@code stableFor} answers. */
    boolean stable(PictureScorer.Weights base, List<Answered> answers, Map<String, double[]> pictures, Collection<String> setAside) {
        int n = answers.size();
        if (n <= settings.stableFor()) {
            return false;
        }
        Set<String> now = new LinkedHashSet<>(top(base, answers, n, pictures, setAside));
        for (int k = n - settings.stableFor(); k < n; k++) {
            if (!now.equals(new LinkedHashSet<>(top(base, answers, k, pictures, setAside)))) {
                return false;
            }
        }
        return true;
    }

    /**
     * For a scenario's choices: how many different choices the given careers would each be closest to. A scenario that every leading
     * career would answer alike separates nothing and is not asked.
     */
    public int choicesReached(List<List<String>> choices, List<String> careers, Map<String, double[]> pictures) {
        Set<Integer> reached = new HashSet<>();
        for (String c : careers) {
            int best = -1;
            double bestValue = -1;
            for (int i = 0; i < choices.size(); i++) {
                double v = closeness(choices.get(i), pictures.get(c));
                if (v > bestValue + 1e-12) {
                    bestValue = v;
                    best = i;
                }
            }
            reached.add(best);
        }
        return reached.size();
    }

    // ---- the say-back --------------------------------------------------------------------------------------------------------

    /**
     * The lines the answers give enough evidence for (item 6C.4): one per kind of work whose evidence, all answers together, comes to at
     * least one full answer's worth either way (an activity that mainly tests it, two that also involve it, or a statement in the
     * student's own words); strong from two full answers' worth. The most evidence first, then the kinds' order; at most
     * {@code maxLines}. Each line names the answers on its side. Only the answers count here, not the picture the check started from.
     */
    public List<Line> sayBack(List<Answered> answers) {
        int size = kinds.size();
        double[] net = new double[size];
        List<List<int[]>> by = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            by.add(new ArrayList<>());
        }
        for (int n = 0; n < answers.size(); n++) {
            for (Evidence e : evidence(answers.get(n))) {
                int i = kinds.indexOf(e.kind());
                if (i >= 0) {
                    net[i] += e.weight();
                    by.get(i).add(new int[] {n + 1, e.weight() > 0 ? 1 : -1});
                }
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            if (Math.abs(net[i]) >= 1 - 1e-9) {
                order.add(i);
            }
        }
        order.sort((a, b) -> {
            int c = Double.compare(Math.abs(net[b]), Math.abs(net[a]));
            return c != 0 ? c : Integer.compare(a, b);
        });
        List<Line> lines = new ArrayList<>();
        for (int i : order.subList(0, Math.min(settings.maxLines(), order.size()))) {
            int sign = net[i] > 0 ? 1 : -1;
            List<Integer> from = by.get(i).stream().filter(p -> p[1] == sign).map(p -> p[0]).distinct().sorted().toList();
            lines.add(new Line(kinds.kinds().get(i).id(), sign > 0 ? Direction.FOR : Direction.AGAINST,
                    Math.abs(net[i]) >= 2 - 1e-9 ? Strength.STRONG : Strength.MILD, from));
        }
        return lines;
    }

    /**
     * The six kinds of interest as a summary (item 6C.4; Decision 102(f)): for each of O*NET's six types, the evidence of the answers
     * for the kinds of work that go with it ({@code work-kinds.json}'s {@code interest_types}); the types with more for than against,
     * the most first, at most two. No number is kept or shown.
     */
    public List<InterestType> leaning(List<Answered> answers) {
        double[] net = new double[kinds.size()];
        for (Answered a : answers) {
            for (Evidence e : evidence(a)) {
                int i = kinds.indexOf(e.kind());
                if (i >= 0) {
                    net[i] += e.weight();
                }
            }
        }
        List<InterestType> types = new ArrayList<>(List.of(InterestType.values()));
        double[] score = new double[types.size()];
        for (InterestType t : types) {
            List<String> named = kinds.interestTypes().getOrDefault(String.valueOf(t.code()), List.of());
            for (int p = 0; p < named.size(); p++) {
                int i = kinds.indexOf(named.get(p));
                // a kind several types name counts only for the type that names it first (its closest), so wanting work for
                // communities reads as helping, not as creating, which also lists it second
                if (i >= 0 && firstPlace(named.get(p)) == p) {
                    score[t.ordinal()] += net[i];
                }
            }
        }
        types.removeIf(t -> score[t.ordinal()] <= 1e-9);
        types.sort((a, b) -> {
            int c = Double.compare(score[b.ordinal()], score[a.ordinal()]);
            return c != 0 ? c : Integer.compare(a.ordinal(), b.ordinal());
        });
        return List.copyOf(types.subList(0, Math.min(2, types.size())));
    }

    /** The earliest place any interest type names this kind at. */
    private int firstPlace(String kind) {
        int best = Integer.MAX_VALUE;
        for (List<String> named : kinds.interestTypes().values()) {
            int p = named.indexOf(kind);
            if (p >= 0) {
                best = Math.min(best, p);
            }
        }
        return best;
    }

    /** The words a line is kept in, by rule, so a flip changes them with it. */
    public static String lineText(WorkKinds.Kind kind, Direction direction) {
        return (direction == Direction.AGAINST ? "Would rather avoid: " : "Would enjoy: ") + kind.label();
    }

    /** Whether two lists of kinds are the same set. */
    static boolean sameKinds(List<String> a, List<String> b) {
        return Objects.equals(new HashSet<>(a), new HashSet<>(b));
    }
}
