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
import com.careerguidance.backend.picture.FieldStrands;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.picture.WorkKinds;

/**
 * The adaptive interest check's rules (Decision 102, R-5; v2 plan 6.20, items 6C.2 and 6C.4; Decision 146): plain arithmetic over the
 * student's picture, the career pictures, the careers' strands and the answers so far, with no model and no network, so the same
 * picture and the same answers always give the same next question and the same say-back.
 *
 * <p><b>What an answer means.</b> Every question names the kinds of work, or the strands, it is about: an activity's "I'd enjoy it" is
 * evidence for its kinds, "I'd rather not" evidence against them, "Not sure" none; a chosen choice of the opener or of a scenario is
 * evidence for that choice's kinds, and a choice not taken is no evidence of anything; a strand question's answers work the same way
 * for its strands; an answer in the student's own words counts by what the model read it as (a strong statement twice a mild one). A
 * question's first kind or strand counts fully, each other one by half.
 *
 * <p><b>The first layer: kinds of work.</b> The check starts from the picture the student already has (their profile, kept lines,
 * marks, memory), adds the answers so far as mild entries, and scores every career with {@link PictureScorer}, set-aside careers out.
 * The careers in the lead are the ones the next question must tell apart: it is the activity not yet asked whose kinds spread those
 * careers most. The opener comes first, always. With nothing known yet every career counts alike. The layer closes from
 * {@code minQuestions} once the five leading careers have not changed for {@code stableFor} answers, or at {@code maxKindQuestions}.
 *
 * <p><b>The second layer: strands within a field</b> (Decision 146). Thirty kinds can tell computing from health but not surgery from
 * radiography. So when the leading careers sit in at most {@code maxFields} fields ({@link FieldStrands}), three to six questions from
 * those fields' strand bank follow, chosen by the same spread rule over the leading careers (a career is close to a strand question when
 * it carries the question's strands), each answer added to the student's strand weights, which reorder the lead within its field
 * through the scorer's strand term. The layer closes from {@code strandMin} once the five leading careers have not changed for two
 * answers, when no question separates them, or at {@code strandMax}. A lead spread over more fields skips it.
 *
 * <p><b>One from outside, framed.</b> Decision 104 counted three careers from other major groups at a quarter weight in every question's
 * spread, so questions far from the student's area came unannounced and read as irrelevant. Now one question comes late, framed ("One
 * from outside your area, so we are not assuming"): the activity the best-placed careers of the major groups the lead does not reach are
 * closest to, relative to the lead.
 *
 * <p><b>The model's questions</b> (Decision 151, superseding Decision 104(f)'s two scenarios). After the bank, while the model may be
 * asked, it writes the questions: {@code modelMin} to {@code modelMax} of them, each an activity or a situation with choices, tagged with
 * kinds of work and strands so they count here as the bank's do. Between the two the phase closes once the five leading careers have
 * held for {@code stableFor} answers. When the model cannot write one, the bank's next activity by the spread rule stands in for it
 * (a fallback question, which counts in the phase like the model's). Never more than {@code maxQuestions} in all.
 */
public final class CheckEngine {

    /** The engine's settings, from {@code app.interest.check}. */
    public record Settings(int minQuestions, int maxKindQuestions, int maxQuestions, int modelMin, int modelMax, int lead, int outside,
            int stableFor, int maxLines, int maxFields, int strandMin, int strandMax) {

        public Settings {
            if (minQuestions < 2 || maxKindQuestions < minQuestions || maxQuestions < maxKindQuestions || maxQuestions > 40
                    || modelMin < 0 || modelMax < modelMin || lead < 2 || outside < 0 || stableFor < 1 || maxLines < 1
                    || maxLines > InterestFacets.MAX || maxFields < 1 || strandMin < 0 || strandMax < strandMin) {
                throw new IllegalStateException("app.interest.check: 2 to 40 questions with the minimum, then the kinds' cap, then the"
                        + " overall cap in order, the model's questions' minimum at most their maximum, a lead of two or more, 1 to "
                        + InterestFacets.MAX + " lines, at least one field, and the strand questions' minimum at most their maximum");
            }
        }
    }

    /** The careers the five leading are read from. */
    static final int TOP = 5;

    /** The strand layer closes once the five leading careers have been the same for this many answers. */
    static final int STRAND_STABLE_FOR = 2;

    /** The say-back offers at most this many strand lines beside the kinds' lines. */
    public static final int STRAND_LINES = 3;

    /** The sentence shown over the one question from outside the student's area (Decision 146). */
    public static final String OUTSIDE_FRAME = "One from outside your area, so we are not assuming.";

    /** What kind of question an answer was to. */
    public enum Type {
        /** The opener, a strand question, an activity of the kinds bank (a fallback one too), a question the model wrote. */
        OPENER, ACTIVITY, STRAND, MODEL
    }

    /** What the model read an answer in the student's own words as: one kind of work, wanted or not, and how strongly. */
    public record Read(String kind, Direction direction, Strength strength) {
    }

    /**
     * One answered question, checked. {@code answer} is an activity's or strand question's {@code enjoy}, {@code unsure} or
     * {@code avoid} (null if it was answered only in words); {@code choice} the opener's or a model situation's chosen choice (null for
     * "Not sure" or words alone); {@code choiceKinds} and {@code choiceStrands} each choice's kinds and strands; {@code kinds} an
     * activity's kinds; {@code strands} a strand question's or a model activity's strands; {@code read} what the model read the
     * student's own words as (empty for none); {@code outside} true for the one activity asked from outside the student's area;
     * {@code fallback} true for a bank activity asked in the model's place (Decision 151).
     */
    public record Answered(Type type, String id, String answer, Integer choice, List<List<String>> choiceKinds, List<String> kinds,
            List<String> strands, List<Read> read, boolean outside, List<List<String>> choiceStrands, boolean fallback) {

        public Answered {
            choiceKinds = choiceKinds == null ? List.of() : List.copyOf(choiceKinds);
            kinds = kinds == null ? List.of() : List.copyOf(kinds);
            strands = strands == null ? List.of() : List.copyOf(strands);
            read = read == null ? List.of() : List.copyOf(read);
            choiceStrands = choiceStrands == null ? List.of() : List.copyOf(choiceStrands);
        }

        /** An answer asked before the model's questions. */
        public Answered(Type type, String id, String answer, Integer choice, List<List<String>> choiceKinds, List<String> kinds,
                List<String> strands, List<Read> read, boolean outside) {
            this(type, id, answer, choice, choiceKinds, kinds, strands, read, outside, List.of(), false);
        }

        /** An answer to the opener or an activity from the kinds bank. */
        public Answered(Type type, String id, String answer, Integer choice, List<List<String>> choiceKinds, List<String> kinds,
                List<Read> read) {
            this(type, id, answer, choice, choiceKinds, kinds, List.of(), read, false);
        }

        /** An answer to a strand question (Decision 146). */
        public static Answered strand(String id, String answer, List<String> strands, List<Read> read) {
            return new Answered(Type.STRAND, id, answer, null, List.of(), List.of(), strands, read, false);
        }

        /** An answer to an activity the model wrote (Decision 151): tapped like the bank's, about its kinds and strands. */
        public static Answered modelActivity(String id, String answer, List<String> kinds, List<String> strands, List<Read> read) {
            return new Answered(Type.MODEL, id, answer, null, List.of(), kinds, strands, read, false, List.of(), false);
        }

        /** An answer to a situation the model wrote (Decision 151): a choice, each about its kinds and strands. */
        public static Answered modelChoice(String id, Integer choice, List<List<String>> choiceKinds, List<List<String>> choiceStrands,
                List<Read> read) {
            return new Answered(Type.MODEL, id, null, choice, choiceKinds, List.of(), List.of(), read, false, choiceStrands, false);
        }

        /** An answer to a bank activity asked in the model's place (Decision 151). */
        public static Answered fallback(String id, String answer, List<String> kinds, List<Read> read) {
            return new Answered(Type.ACTIVITY, id, answer, null, List.of(), kinds, List.of(), read, false, List.of(), true);
        }

        /** Whether this was asked in the model's part of the check (by the model, or by the bank in its place). */
        public boolean late() {
            return type == Type.MODEL || fallback;
        }
    }

    /** One piece of evidence about a kind of work, signed (positive for wanted), at its weight. */
    record Evidence(String kind, double weight) {
    }

    /** One piece of evidence about a strand, signed, at its weight. */
    record StrandEvidence(String strand, double weight) {
    }

    /** Where the check starts from: the student's weights for the kinds of work and for the strands, from their picture. */
    public record Start(PictureScorer.Weights kinds, PictureScorer.StrandWeights strands) {

        public Start(PictureScorer.Weights kinds) {
            this(kinds, PictureScorer.StrandWeights.NONE);
        }
    }

    /** The careers the check ranks: their pictures, each one's KeSCO major group, and each one's field ({@link FieldStrands}). */
    public record Careers(Map<String, double[]> pictures, Map<String, String> majorGroup, Map<String, String> fieldOf) {
    }

    /**
     * What comes next. {@code activity} for {@code ASK}; {@code strand} for {@code ASK_STRAND}; {@code frame} a sentence shown over the
     * question (the first strand question's, and the outside question's), null for none; {@code outside} true for the one question
     * from outside the student's area; {@code lead} the careers still close, for {@code MODEL} (Decision 151).
     */
    public record Next(What what, QuestionBank.Activity activity, StrandBank.Question strand, String frame, boolean outside,
            List<String> lead) {

        public enum What {
            OPENER, ASK, ASK_STRAND, MODEL, STOP
        }

        static Next of(What what) {
            return new Next(what, null, null, null, false, List.of());
        }
    }

    /** A line the say-back offers: a kind of work, for or against, strong or mild, and the numbers of the answers it came from. */
    public record Line(String kind, Direction direction, Strength strength, List<Integer> from) {
    }

    /** A line the say-back offers about a strand within a field (Decision 146). */
    public record StrandLine(String strand, Direction direction, Strength strength, List<Integer> from) {
    }

    private final WorkKinds kinds;
    private final QuestionBank bank;
    private final FieldStrands strands;
    private final StrandBank strandBank;
    private final Settings settings;

    public CheckEngine(WorkKinds kinds, QuestionBank bank, FieldStrands strands, StrandBank strandBank, Settings settings) {
        this.kinds = kinds;
        this.bank = bank;
        this.strands = strands;
        this.strandBank = strandBank;
        this.settings = settings;
    }

    public Settings settings() {
        return settings;
    }

    public QuestionBank bank() {
        return bank;
    }

    public StrandBank strandBank() {
        return strandBank;
    }

    public FieldStrands strands() {
        return strands;
    }

    // ---- evidence ------------------------------------------------------------------------------------------------------------

    /** What one answer says about the kinds of work; a "Not sure" says nothing. */
    static List<Evidence> evidence(Answered a) {
        List<Evidence> out = new ArrayList<>();
        // an activity's tap, the bank's or the model's (Decision 151)
        if ((a.type() == Type.ACTIVITY || a.type() == Type.MODEL) && a.answer() != null) {
            double sign = sign(a.answer());
            if (sign != 0) {
                for (int i = 0; i < a.kinds().size(); i++) {
                    out.add(new Evidence(a.kinds().get(i), sign * QuestionBank.weight(i)));
                }
            }
        }
        if ((a.type() == Type.OPENER || a.type() == Type.MODEL) && a.choice() != null && a.choice() >= 0
                && a.choice() < a.choiceKinds().size()) {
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
     * What one answer says about the strands (Decision 146): a strand question's tap, and (Decision 151) a model activity's tap or a
     * model situation's chosen choice by the strands the model tagged them with; words are read as kinds.
     */
    static List<StrandEvidence> strandEvidence(Answered a) {
        List<StrandEvidence> out = new ArrayList<>();
        if ((a.type() == Type.STRAND || a.type() == Type.MODEL) && a.answer() != null) {
            double sign = sign(a.answer());
            if (sign != 0) {
                for (int i = 0; i < a.strands().size(); i++) {
                    out.add(new StrandEvidence(a.strands().get(i), sign * QuestionBank.weight(i)));
                }
            }
        }
        if (a.type() == Type.MODEL && a.choice() != null && a.choice() >= 0 && a.choice() < a.choiceStrands().size()) {
            List<String> chosen = a.choiceStrands().get(a.choice());
            for (int i = 0; i < chosen.size(); i++) {
                out.add(new StrandEvidence(chosen.get(i), QuestionBank.weight(i)));
            }
        }
        return out;
    }

    private static double sign(String answer) {
        return switch (answer) {
            case "enjoy" -> 1;
            case "avoid" -> -1;
            default -> 0;
        };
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

    /** The student's strand weights with the answers added, by the same rule. */
    PictureScorer.StrandWeights strandWeights(PictureScorer.StrandWeights base, List<Answered> answers) {
        PictureScorer.StrandWeights w = base;
        for (Answered a : answers) {
            for (StrandEvidence e : strandEvidence(a)) {
                if (strands.find(e.strand()).isPresent()) {
                    w = w.plus(e.strand(), 0.5 * e.weight());
                }
            }
        }
        return w;
    }

    // ---- the next question -----------------------------------------------------------------------------------------------------

    /** Every career in order, from the picture and the answers so far: the kinds place it among all, the strands within its field. */
    List<PictureScorer.Scored> rank(Start start, List<Answered> answers, Careers careers, Collection<String> setAside) {
        PictureScorer.Weights w = weights(start.kinds(), answers);
        Map<String, Double> terms = PictureScorer.strandTerms(strandWeights(start.strands(), answers), strands, careers.fieldOf(),
                careers.pictures().keySet());
        return PictureScorer.rank(w, careers.pictures(), Map.of(), setAside, terms);
    }

    /** The careers the next question must tell apart, and the best placed of each major group the lead does not reach. */
    record Candidates(List<String> lead, List<String> outside) {
    }

    Candidates candidates(Start start, List<Answered> answers, Careers careers, Collection<String> setAside) {
        List<String> order = rank(start, answers, careers, setAside).stream().map(PictureScorer.Scored::careerId).toList();
        if (!weights(start.kinds(), answers).any()) {
            return new Candidates(order, List.of());
        }
        List<String> lead = order.subList(0, Math.min(settings.lead(), order.size()));
        Set<String> groups = new HashSet<>();
        lead.forEach(c -> groups.add(careers.majorGroup().getOrDefault(c, "")));
        List<String> outside = new ArrayList<>();
        for (String c : order.subList(lead.size(), order.size())) {
            if (outside.size() >= settings.outside()) {
                break;
            }
            if (groups.add(careers.majorGroup().getOrDefault(c, ""))) {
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

    /** How close a career is to a strand question: the weighted share of the question's strands it carries. */
    double strandCloseness(List<String> tags, String careerId) {
        List<String> carried = strands.strandsOf(careerId);
        double total = 0;
        double sum = 0;
        for (int i = 0; i < tags.size(); i++) {
            double w = QuestionBank.weight(i);
            sum += carried.contains(tags.get(i)) ? w : 0;
            total += w;
        }
        return total == 0 ? 0 : sum / total;
    }

    /** How much a question's kinds spread the leading careers: the standard deviation of their closeness to it. */
    double separation(List<String> tags, List<String> lead, Map<String, double[]> pictures) {
        return spread(lead.stream().map(c -> closeness(tags, pictures.get(c))).toList());
    }

    /** How much a strand question spreads the leading careers. */
    double strandSeparation(List<String> tags, List<String> lead) {
        return spread(lead.stream().map(c -> strandCloseness(tags, c)).toList());
    }

    private static double spread(List<Double> values) {
        if (values.isEmpty()) {
            return 0;
        }
        double mean = values.stream().mapToDouble(Double::doubleValue).sum() / values.size();
        double squares = values.stream().mapToDouble(v -> (v - mean) * (v - mean)).sum() / values.size();
        return Math.sqrt(Math.max(squares, 0));
    }

    /** The five leading careers after the first {@code n} answers. */
    List<String> top(Start start, List<Answered> answers, int n, Careers careers, Collection<String> setAside) {
        return rank(start, answers.subList(0, n), careers, setAside).stream().limit(TOP).map(PictureScorer.Scored::careerId).toList();
    }

    /**
     * What follows these answers.
     *
     * @param start the student's weights from their picture before the check
     * @param modelAllowed whether the model may be asked to write the next question now (Decision 151); when not, the check stops where
     *        the model's questions would begin
     */
    public Next next(Start start, List<Answered> answers, Careers careers, Collection<String> setAside, boolean modelAllowed) {
        if (answers.isEmpty()) {
            return Next.of(Next.What.OPENER);
        }
        int n = answers.size();
        if (n >= settings.maxQuestions()) {
            return Next.of(Next.What.STOP);
        }
        int kindAsked = (int) answers.stream()
                .filter(a -> a.type() == Type.OPENER || (a.type() == Type.ACTIVITY && !a.outside() && !a.fallback())).count();
        int strandAsked = (int) answers.stream().filter(a -> a.type() == Type.STRAND).count();
        boolean outsideAsked = answers.stream().anyMatch(Answered::outside);
        // the model's part (Decision 151): once it has begun, the bank's layers stay closed
        int late = (int) answers.stream().filter(Answered::late).count();
        Set<String> asked = new HashSet<>();
        answers.forEach(a -> asked.add(a.id()));
        Candidates candidates = candidates(start, answers, careers, setAside);
        List<String> lead = candidates.lead();

        // the first layer: the kinds of work, closed once a strand, outside or late question has been asked
        boolean kindsOpen = strandAsked == 0 && !outsideAsked && late == 0 && kindAsked < settings.maxKindQuestions();
        if (kindsOpen) {
            QuestionBank.Activity best = null;
            double bestSpread = -1;
            for (QuestionBank.Activity activity : bank.activities()) {
                if (asked.contains(activity.id())) {
                    continue;
                }
                double s = separation(activity.kinds(), lead, careers.pictures());
                if (s > bestSpread + 1e-12) {
                    bestSpread = s;
                    best = activity;
                }
            }
            boolean settled = kindAsked >= settings.minQuestions()
                    && (best == null || stable(start, answers, careers, setAside, settings.stableFor()));
            if (!settled && best != null) {
                return new Next(Next.What.ASK, best, null, null, false, List.of());
            }
        }

        // the second layer: strands, while the lead sits in few enough fields (Decision 146)
        boolean strandsOpen = !outsideAsked && late == 0 && strandAsked < settings.strandMax();
        List<String> fields = new ArrayList<>(new LinkedHashSet<>(lead.stream().map(careers.fieldOf()::get).filter(Objects::nonNull).toList()));
        if (strandsOpen && !fields.isEmpty() && fields.size() <= settings.maxFields()) {
            StrandBank.Question best = null;
            double bestSpread = 1e-9;
            for (StrandBank.Question q : strandBank.questions()) {
                if (asked.contains(q.id()) || !fields.contains(q.fieldId())) {
                    continue;
                }
                double s = strandSeparation(q.strands(), lead);
                if (s > bestSpread + 1e-12) {
                    bestSpread = s;
                    best = q;
                }
            }
            if (best != null && (strandAsked < settings.strandMin() || !stable(start, answers, careers, setAside, STRAND_STABLE_FOR))) {
                return new Next(Next.What.ASK_STRAND, null, best, strandAsked == 0 ? strandFrame(fields) : null, false, List.of());
            }
        }

        // one from outside the student's area, late and framed (Decision 146)
        if (!outsideAsked && late == 0 && !candidates.outside().isEmpty()) {
            QuestionBank.Activity best = null;
            double bestGap = -1;
            for (QuestionBank.Activity activity : bank.activities()) {
                if (asked.contains(activity.id())) {
                    continue;
                }
                double far = candidates.outside().stream().mapToDouble(c -> closeness(activity.kinds(), careers.pictures().get(c)))
                        .average().orElse(0);
                double near = lead.stream().mapToDouble(c -> closeness(activity.kinds(), careers.pictures().get(c))).average().orElse(0);
                if (far - near > bestGap + 1e-12) {
                    bestGap = far - near;
                    best = activity;
                }
            }
            if (best != null) {
                return new Next(Next.What.ASK, best, null, OUTSIDE_FRAME, true, List.of());
            }
        }

        // the model's questions (Decision 151): at least modelMin, at most modelMax, closing between once the lead holds
        boolean settledLate = late >= settings.modelMin() && stable(start, answers, careers, setAside, settings.stableFor());
        if (modelAllowed && late < settings.modelMax() && !settledLate && lead.size() >= 2) {
            return new Next(Next.What.MODEL, null, null, null, false, lead.subList(0, Math.min(settings.lead(), lead.size())));
        }
        return Next.of(Next.What.STOP);
    }

    /**
     * The bank's activity asked in the model's place when the model could not write a question (Decision 151): the one not yet asked
     * whose kinds spread the leading careers most, or STOP when every activity has been asked.
     */
    public Next fallback(Start start, List<Answered> answers, Careers careers, Collection<String> setAside) {
        Set<String> asked = new HashSet<>();
        answers.forEach(a -> asked.add(a.id()));
        List<String> lead = candidates(start, answers, careers, setAside).lead();
        QuestionBank.Activity best = null;
        double bestSpread = -1;
        for (QuestionBank.Activity activity : bank.activities()) {
            if (asked.contains(activity.id())) {
                continue;
            }
            double s = separation(activity.kinds(), lead, careers.pictures());
            if (s > bestSpread + 1e-12) {
                bestSpread = s;
                best = activity;
            }
        }
        return best == null ? Next.of(Next.What.STOP) : new Next(Next.What.ASK, best, null, null, false, List.of());
    }

    /**
     * For a model situation's choices tagged with strands (Decision 151): how many different choices the given careers would each be
     * closest to by the strands they carry; a career that carries none of any choice's strands reaches none.
     */
    public int strandChoicesReached(List<List<String>> choiceStrands, List<String> careers) {
        Set<Integer> reached = new HashSet<>();
        for (String c : careers) {
            int best = -1;
            double bestValue = 0;
            for (int i = 0; i < choiceStrands.size(); i++) {
                double v = choiceStrands.get(i).isEmpty() ? 0 : strandCloseness(choiceStrands.get(i), c);
                if (v > bestValue + 1e-12) {
                    bestValue = v;
                    best = i;
                }
            }
            if (best >= 0) {
                reached.add(best);
            }
        }
        return reached.size();
    }

    /** The sentence over the first strand question: which field, or two, the answers point towards. */
    String strandFrame(List<String> fields) {
        List<String> names = fields.stream().map(id -> strands.field(id).map(FieldStrands.Field::shortName).orElse(id)).toList();
        if (names.size() == 1) {
            return "Your answers point towards " + names.get(0) + ". A few questions about which part of it suits you.";
        }
        return "Your answers point towards " + String.join(" and ", names) + ". A few questions about which parts of them suit you.";
    }

    /** True when the five leading careers have been the same for the last {@code window} answers. */
    boolean stable(Start start, List<Answered> answers, Careers careers, Collection<String> setAside, int window) {
        int n = answers.size();
        if (n <= window) {
            return false;
        }
        Set<String> now = new LinkedHashSet<>(top(start, answers, n, careers, setAside));
        for (int k = n - window; k < n; k++) {
            if (!now.equals(new LinkedHashSet<>(top(start, answers, k, careers, setAside)))) {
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
     * The strand lines the answers give enough evidence for (Decision 146), by the same rule as the kinds' lines: one per strand with at
     * least one full answer's worth either way, strong from two, the most evidence first, at most {@link #STRAND_LINES}.
     */
    public List<StrandLine> strandLines(List<Answered> answers) {
        List<String> ids = strands.strandIds();
        double[] net = new double[ids.size()];
        List<List<int[]>> by = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            by.add(new ArrayList<>());
        }
        for (int n = 0; n < answers.size(); n++) {
            for (StrandEvidence e : strandEvidence(answers.get(n))) {
                int i = ids.indexOf(e.strand());
                if (i >= 0) {
                    net[i] += e.weight();
                    by.get(i).add(new int[] {n + 1, e.weight() > 0 ? 1 : -1});
                }
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            if (Math.abs(net[i]) >= 1 - 1e-9) {
                order.add(i);
            }
        }
        order.sort((a, b) -> {
            int c = Double.compare(Math.abs(net[b]), Math.abs(net[a]));
            return c != 0 ? c : Integer.compare(a, b);
        });
        List<StrandLine> lines = new ArrayList<>();
        for (int i : order.subList(0, Math.min(STRAND_LINES, order.size()))) {
            int sign = net[i] > 0 ? 1 : -1;
            List<Integer> from = by.get(i).stream().filter(p -> p[1] == sign).map(p -> p[0]).distinct().sorted().toList();
            lines.add(new StrandLine(ids.get(i), sign > 0 ? Direction.FOR : Direction.AGAINST,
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

    /** The words a strand line is kept in (Decision 146): "Would enjoy: AI and data, within computing". */
    public static String strandLineText(FieldStrands strands, String strandId, Direction direction) {
        return (direction == Direction.AGAINST ? "Would rather avoid: " : "Would enjoy: ") + strands.labelWithField(strandId);
    }

    /** Whether two lists of kinds are the same set. */
    static boolean sameKinds(List<String> a, List<String> b) {
        return Objects.equals(new HashSet<>(a), new HashSet<>(b));
    }
}
