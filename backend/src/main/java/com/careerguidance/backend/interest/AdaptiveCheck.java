package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongFunction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.assistant.FixedReplies;
import com.careerguidance.backend.assistant.InputScreen;
import com.careerguidance.backend.interest.CheckEngine.Answered;
import com.careerguidance.backend.interest.CheckEngine.Line;
import com.careerguidance.backend.interest.CheckEngine.Read;
import com.careerguidance.backend.interest.CheckEngine.Type;
import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Label;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.picture.PictureScorer;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.picture.WorkKinds;

/**
 * The adaptive interest check (Decision 102, R-5 and R-6; v2 plan 6.20, items 6C.2 to 6C.4), in place of the O*NET Mini Interest
 * Profiler's two parts. It starts from the student's picture, opens with work with people, things, ideas or data, and asks each next
 * question by the rules of {@link CheckEngine}: quick activities from the platform's own bank, then up to two scenarios the model writes
 * for the closest careers ({@link ScenarioWriter}). An answer in the student's own words is read into fields by the model
 * ({@link OwnWordsReader}) after the input screen has passed it; one that suggests distress gets the platform's fixed reply and no
 * model call. At the end the say-back offers lines, each a kind of work for or against with the answers it came from, and the six kinds
 * of interest as a summary.
 *
 * <p>Stateless, as the check before it: the client sends back the questions and answers so far, and nothing is stored until the student
 * presses Finish, and then only the lines they kept and the summary, never an answer. What the client sends back is checked against the
 * bank: an activity or the opener is the bank's own, by its identifier; a scenario's words and tags are what this server wrote, as far as
 * the tags go (every tag a kind of work), and only ever change the sender's own check. Every call acts for the student the token names.
 */
public class AdaptiveCheck {

    private static final Logger log = LoggerFactory.getLogger(AdaptiveCheck.class);

    static final int MAX_OWN_WORDS = 300;
    static final String SCENARIO = "S";

    /** One choice of a scenario, as the server wrote it and the client sends it back. */
    public record AskedChoice(String text, List<String> kinds) {
    }

    /** What the model read an answer in the student's own words as, as the client sends it back. */
    public record ReadView(String kind, String direction, String strength) {
    }

    /**
     * One question the student was asked, with their answer. {@code id}: the opener's, an activity's, or {@code S1} and {@code S2} for
     * a scenario. {@code answer}: an activity's {@code enjoy}, {@code unsure} or {@code avoid}, or {@code unsure} for "Not sure" to the
     * opener or a scenario. {@code choice}: the opener's or a scenario's chosen choice, from 0. {@code question} and {@code choices}: a
     * scenario's words and tagged choices. {@code ownWords}: the student's own words, if any; {@code read}: what the server read them as.
     */
    public record Asked(String id, String answer, Integer choice, String question, List<AskedChoice> choices, String ownWords,
            List<ReadView> read, Boolean outside) {

        public Asked(String id, String answer, Integer choice, String question, List<AskedChoice> choices, String ownWords,
                List<ReadView> read) {
            this(id, answer, choice, question, choices, ownWords, read, null);
        }
    }

    /**
     * A question as the screen shows it. {@code type} is {@code activity} (the three answers; a strand question too) or {@code choice}
     * (the opener or a scenario); {@code kinds} are a scenario's choices' tags, which the client sends back with the answer (empty
     * otherwise); {@code frame} a sentence shown over the question (Decision 146: the first strand question's and the outside
     * question's), null for none; {@code outside} true for the one question from outside the student's area, sent back with the answer.
     */
    public record Question(String id, String type, int number, int of, String text, List<String> choices, List<List<String>> kinds,
            String frame, boolean outside) {

        public Question(String id, String type, int number, int of, String text, List<String> choices, List<List<String>> kinds) {
            this(id, type, number, of, text, choices, kinds, null, false);
        }
    }

    /**
     * A line of the say-back: its kind of work (or null for a line about a strand), the words it is kept in, the label a flip rewrites
     * them from, for or against, strong or mild, the numbers of the answers it came from, and the strand it is about (Decision 146;
     * null for a line about a kind).
     */
    public record LineView(String kind, String text, String label, String direction, String strength, List<Integer> from, String strand) {
    }

    /**
     * What comes next: {@code question}, {@code sayback} (with the lines and the summary, possibly empty), or {@code distress} (with the
     * fixed message). {@code read} gives, by answer number, what the server read the answers in the student's own words as.
     */
    public record Step(String next, Question question, Map<Integer, List<ReadView>> read, List<LineView> lines, List<String> leaning,
            String message) {
    }

    /** A line the student kept: its kind or strand and direction (which they may have flipped), or their own edited words. */
    public record KeptLine(String kind, String strand, String direction, String text, boolean edited) {

        public KeptLine(String kind, String direction, String text, boolean edited) {
            this(kind, null, direction, text, edited);
        }
    }

    /** The check as saved: the result and the lines kept. */
    public record Saved(InterestChecks.Check check, List<String> lines) {
    }

    private final CheckEngine engine;
    private final WorkKinds kinds;
    private final CareerPictures careers;
    private final StudentPicture picture;
    private final LongFunction<Set<String>> setAside;
    private final InputScreen screen;
    private final OwnWordsReader reader;
    private final ScenarioWriter writer;
    private final InterestChecks checks;
    private final InterestFacets facets;
    private final MemoryStore memory;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public AdaptiveCheck(CheckEngine engine, CareerPictures careers, StudentPicture picture, LongFunction<Set<String>> setAside,
            InputScreen screen, OwnWordsReader reader, ScenarioWriter writer, InterestChecks checks, InterestFacets facets,
            MemoryStore memory, JdbcTemplate jdbc, TransactionTemplate tx) {
        this.engine = engine;
        this.kinds = careers.kinds();
        this.careers = careers;
        this.picture = picture;
        this.setAside = setAside;
        this.screen = screen;
        this.reader = reader;
        this.writer = writer;
        this.checks = checks;
        this.facets = facets;
        this.memory = memory;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public CheckEngine engine() {
        return engine;
    }

    /**
     * The next question, or the say-back.
     *
     * @param finish the student pressed Finish now
     * @throws IllegalArgumentException a question or answer sent back is not one this check could have asked or accepted
     * @throws com.careerguidance.backend.knowledge.ModelUnavailableException an answer in the student's own words could not be read
     */
    public Step next(long userId, List<Asked> asked, boolean finish) {
        List<Asked> sent = asked == null ? List.of() : asked;
        if (distress(sent)) {
            return new Step("distress", null, Map.of(), List.of(), List.of(), FixedReplies.DISTRESS);
        }
        valid(sent, Map.of(), false);
        Map<Integer, List<ReadView>> fresh = readNew(userId, sent);
        List<Answered> answers = valid(sent, fresh, false);
        if (finish && !answers.isEmpty()) {
            return sayBack(answers, fresh);
        }
        StudentPicture.Picture current = picture.current(userId);
        CheckEngine.Start start = new CheckEngine.Start(PictureScorer.weights(current.work(), kinds),
                PictureScorer.strandWeights(current.strands(), careers.strands()));
        Map<String, double[]> pictures = careers.all();
        CheckEngine.Careers all = new CheckEngine.Careers(pictures, majorGroups(), careers.fields());
        Set<String> aside = setAside.apply(userId);
        CheckEngine.Next next = engine.next(start, answers, all, aside, true);
        if (next.what() == CheckEngine.Next.What.SCENARIO) {
            ScenarioWriter.Scenario scenario = scenario(userId, next.lead(), pictures, sent);
            if (scenario != null) {
                long count = answers.stream().filter(a -> a.type() == Type.SCENARIO).count();
                return question(new Question(SCENARIO + (count + 1), "choice", answers.size() + 1, engine.settings().maxQuestions(),
                        scenario.text(), scenario.choices(), scenario.kinds()), fresh);
            }
            next = engine.next(start, answers, all, aside, false);
        }
        List<String> answerTexts = engine.bank().answers().stream().map(QuestionBank.Choice::text).toList();
        return switch (next.what()) {
            case OPENER -> {
                QuestionBank.Opener op = engine.bank().opener();
                yield question(new Question(op.id(), "choice", 1, engine.settings().maxQuestions(), op.text(),
                        op.choices().stream().map(QuestionBank.Choice::text).toList(), List.of()), fresh);
            }
            case ASK -> question(new Question(next.activity().id(), "activity", answers.size() + 1, engine.settings().maxQuestions(),
                    next.activity().text(), answerTexts, List.of(), next.frame(), next.outside()), fresh);
            // Decision 146: a strand question is answered like an activity; the first carries the sentence naming the field
            case ASK_STRAND -> question(new Question(next.strand().id(), "activity", answers.size() + 1, engine.settings().maxQuestions(),
                    next.strand().text(), answerTexts, List.of(), next.frame(), false), fresh);
            default -> sayBack(answers, fresh);
        };
    }

    private static Step question(Question question, Map<Integer, List<ReadView>> read) {
        return new Step("question", question, read, List.of(), List.of(), null);
    }

    private Step sayBack(List<Answered> answers, Map<Integer, List<ReadView>> read) {
        List<LineView> lines = new ArrayList<>();
        for (Line line : engine.sayBack(answers)) {
            WorkKinds.Kind kind = kinds.find(line.kind()).orElseThrow();
            lines.add(new LineView(kind.id(), CheckEngine.lineText(kind, line.direction()), kind.label(), line.direction().stored(),
                    line.strength().stored(), line.from(), null));
        }
        // Decision 146: the strand lines after the kinds' lines, each labelled with its field so a flip rewrites it the same way
        for (CheckEngine.StrandLine line : engine.strandLines(answers)) {
            lines.add(new LineView(null, CheckEngine.strandLineText(careers.strands(), line.strand(), line.direction()),
                    careers.strands().labelWithField(line.strand()), line.direction().stored(), line.strength().stored(), line.from(),
                    line.strand()));
        }
        List<String> leaning = engine.leaning(answers).stream().map(InterestType::label).toList();
        log.info("Interest check: {} answered, {} line(s) said back", answers.size(), lines.size());
        return new Step("sayback", null, read, List.copyOf(lines), leaning, null);
    }

    private ScenarioWriter.Scenario scenario(long userId, List<String> lead, Map<String, double[]> pictures, List<Asked> sent) {
        Map<String, ScenarioWriter.Career> info = new LinkedHashMap<>();
        List<String> titles = new ArrayList<>();
        jdbc.query("SELECT career_id, title, description FROM career_records WHERE status = 'active' ORDER BY career_id", rs -> {
            titles.add(rs.getString("title"));
            info.put(rs.getString("career_id"), new ScenarioWriter.Career(rs.getString("career_id"), rs.getString("title"),
                    rs.getString("description")));
        });
        List<ScenarioWriter.Career> careersShown = lead.stream().map(info::get).filter(java.util.Objects::nonNull).toList();
        List<String> earlier = sent.stream().filter(a -> a.question() != null).map(Asked::question).toList();
        return writer.write(userId, careersShown, pictures, earlier, ScenarioWriter.titleWords(titles),
                choices -> engine.choicesReached(choices, lead, pictures));
    }

    private Map<String, String> majorGroups() {
        Map<String, String> group = new HashMap<>();
        jdbc.query("SELECT career_id, kesco_code FROM career_records WHERE status = 'active'", rs -> {
            String code = rs.getString("kesco_code");
            group.put(rs.getString("career_id"), code == null || code.isEmpty() ? "" : code.substring(0, 1));
        });
        return group;
    }

    // ---- what is sent back, checked ------------------------------------------------------------------------------------------------

    private boolean distress(List<Asked> sent) {
        for (Asked one : sent) {
            if (one != null && one.ownWords() != null && !one.ownWords().isBlank() && screen.screen(one.ownWords()).distress()) {
                return true;
            }
        }
        return false;
    }

    /** Reads the answers in the student's own words that were not read yet, in one call; by answer number. */
    private Map<Integer, List<ReadView>> readNew(long userId, List<Asked> sent) {
        List<Integer> numbers = new ArrayList<>();
        List<OwnWordsReader.Said> said = new ArrayList<>();
        for (int i = 0; i < sent.size(); i++) {
            Asked one = sent.get(i);
            if (one != null && one.ownWords() != null && !one.ownWords().isBlank() && one.read() == null
                    && one.ownWords().strip().length() <= MAX_OWN_WORDS) {
                numbers.add(i + 1);
                said.add(new OwnWordsReader.Said(questionText(one), MemoryStore.clean(one.ownWords(), MAX_OWN_WORDS)));
            }
        }
        if (said.isEmpty()) {
            return Map.of();
        }
        List<List<Read>> reads = reader.read(userId, said);
        Map<Integer, List<ReadView>> out = new LinkedHashMap<>();
        for (int i = 0; i < numbers.size(); i++) {
            out.put(numbers.get(i), reads.get(i).stream()
                    .map(r -> new ReadView(r.kind(), r.direction().stored(), r.strength().stored())).toList());
        }
        return out;
    }

    private String questionText(Asked one) {
        if (one.question() != null) {
            return MemoryStore.clean(one.question(), ScenarioWriter.MAX_QUESTION);
        }
        if (engine.bank().opener().id().equals(one.id())) {
            return engine.bank().opener().text();
        }
        if (StrandBank.isStrandId(one.id())) {
            return engine.strandBank().question(one.id()).map(q -> "Would you enjoy this? " + q.text()).orElse("");
        }
        return engine.bank().activity(one.id()).map(a -> "Would you enjoy this? " + a.text()).orElse("");
    }

    /**
     * The answers sent back, checked and read into evidence; {@code fresh} holds readings made in this request.
     *
     * @param saving an answer in words must come with its reading (Finish never calls the model)
     */
    List<Answered> valid(List<Asked> sent, Map<Integer, List<ReadView>> fresh, boolean saving) {
        if (sent.size() > engine.settings().maxQuestions()) {
            throw new IllegalArgumentException("There are at most " + engine.settings().maxQuestions() + " questions.");
        }
        Set<String> ids = new HashSet<>();
        List<Answered> out = new ArrayList<>();
        int scenarios = 0;
        for (int i = 0; i < sent.size(); i++) {
            Asked one = sent.get(i);
            if (one == null || one.id() == null || !ids.add(one.id())) {
                throw new IllegalArgumentException("A question is not one this check asks.");
            }
            String words = one.ownWords() == null || one.ownWords().isBlank() ? null : one.ownWords().strip();
            if (words != null && words.length() > MAX_OWN_WORDS) {
                throw new IllegalArgumentException("Say it in at most " + MAX_OWN_WORDS + " characters.");
            }
            List<Read> read = reads(fresh.containsKey(i + 1) ? fresh.get(i + 1) : one.read());
            if (words != null && read == null) {
                if (saving) {
                    throw new IllegalArgumentException("An answer in your own words was not read yet. Go back to it and press Next.");
                }
                read = List.of();
            }
            if (words == null) {
                read = List.of();
            }
            QuestionBank.Opener op = engine.bank().opener();
            boolean unsure = "unsure".equals(one.answer());
            if (i == 0 || one.id().equals(op.id())) {
                if (i != 0 || !one.id().equals(op.id())) {
                    throw new IllegalArgumentException("A question is not one this check asks.");
                }
                Integer choice = choice(one, op.choices().size(), unsure, words);
                out.add(new Answered(Type.OPENER, op.id(), null, choice, op.choices().stream().map(QuestionBank.Choice::kinds).toList(),
                        List.of(), read));
            } else if (StrandBank.isStrandId(one.id())) {
                // Decision 146: a strand question, the bank's own by its identifier
                StrandBank.Question strand = engine.strandBank().question(one.id())
                        .orElseThrow(() -> new IllegalArgumentException("A question is not one this check asks."));
                out.add(Answered.strand(strand.id(), tapped(one, words), strand.strands(), read));
            } else if (one.id().matches("S\\d+")) {
                if (!one.id().equals(SCENARIO + (++scenarios)) || scenarios > engine.settings().maxScenarios()) {
                    throw new IllegalArgumentException("A question is not one this check asks.");
                }
                List<List<String>> tags = scenarioChoices(one);
                Integer choice = choice(one, tags.size(), unsure, words);
                out.add(new Answered(Type.SCENARIO, one.id(), null, choice, tags, List.of(), read));
            } else {
                QuestionBank.Activity activity = engine.bank().activity(one.id())
                        .orElseThrow(() -> new IllegalArgumentException("A question is not one this check asks."));
                // the one question from outside the student's area is sent back marked (Decision 146); the mark only tells the engine
                // that it has been asked, and changes nothing but the sender's own check
                out.add(new Answered(Type.ACTIVITY, activity.id(), tapped(one, words), null, List.of(), activity.kinds(), List.of(), read,
                        Boolean.TRUE.equals(one.outside())));
            }
        }
        return out;
    }

    /** An activity's or a strand question's tapped answer, checked: enjoy, unsure or avoid, or none when answered in words alone. */
    private static String tapped(Asked one, String words) {
        String answer = one.answer();
        if (answer != null && !List.of("enjoy", "unsure", "avoid").contains(answer)) {
            throw new IllegalArgumentException("Answer each question with one of its answers or in your own words.");
        }
        if (answer == null && words == null) {
            throw new IllegalArgumentException("Answer each question with one of its answers or in your own words.");
        }
        return answer;
    }

    private static Integer choice(Asked one, int size, boolean unsure, String words) {
        if (one.choice() != null && (one.choice() < 0 || one.choice() >= size)) {
            throw new IllegalArgumentException("Answer each question with one of its choices or in your own words.");
        }
        if (one.choice() == null && !unsure && words == null) {
            throw new IllegalArgumentException("Answer each question with one of its choices or in your own words.");
        }
        return one.choice();
    }

    private List<List<String>> scenarioChoices(Asked one) {
        if (one.question() == null || one.question().isBlank() || one.question().length() > ScenarioWriter.MAX_QUESTION
                || one.choices() == null || one.choices().size() < 2 || one.choices().size() > 4) {
            throw new IllegalArgumentException("A question is not one this check asks.");
        }
        List<List<String>> tags = new ArrayList<>();
        for (AskedChoice c : one.choices()) {
            if (c == null || c.text() == null || c.text().isBlank() || c.text().length() > ScenarioWriter.MAX_CHOICE || c.kinds() == null
                    || c.kinds().isEmpty() || c.kinds().size() > 2 || c.kinds().stream().distinct().count() != c.kinds().size()
                    || c.kinds().stream().anyMatch(k -> kinds.indexOf(k) < 0)) {
                throw new IllegalArgumentException("A question is not one this check asks.");
            }
            tags.add(List.copyOf(c.kinds()));
        }
        return tags;
    }

    /** A reading sent back, checked: null for none sent; a kind, direction or strength not allowed is refused. */
    private List<Read> reads(List<ReadView> sent) {
        if (sent == null) {
            return null;
        }
        if (sent.size() > OwnWordsReader.MAX_PER_ANSWER) {
            throw new IllegalArgumentException("A question is not one this check asks.");
        }
        List<Read> out = new ArrayList<>();
        for (ReadView r : sent) {
            Direction d = r == null ? null : Direction.of(r.direction());
            Strength s = r == null ? null : Strength.of(r.strength());
            if (d == null || s == null || kinds.indexOf(r.kind()) < 0) {
                throw new IllegalArgumentException("A question is not one this check asks.");
            }
            out.add(new Read(r.kind(), d, s));
        }
        return out;
    }

    // ---- Finish --------------------------------------------------------------------------------------------------------------

    /**
     * Keeps the check: the summary in place of any earlier result (a saved Mini-IP result goes, R-6), and the lines the student kept in
     * place of the lines they had, each with its kind and direction, or in their own edited words (labelled afterwards, as before); a
     * copy of each in memory when memory is on. The say-back is worked out again from the answers, so a line not offered cannot be kept.
     *
     * @return the saved check, or empty when the answers gave nothing to keep (no line and no lean): nothing is saved then
     * @throws IllegalArgumentException the answers or the lines are not ones this check could have; nothing is saved
     */
    public Optional<Saved> save(long userId, List<Asked> asked, List<KeptLine> kept) {
        List<Asked> sent = asked == null ? List.of() : asked;
        if (sent.isEmpty()) {
            throw new IllegalArgumentException("Answer at least one question first.");
        }
        if (distress(sent)) {
            throw new IllegalArgumentException("Go back and change the answer that stopped the check, or finish without it.");
        }
        List<Answered> answers = valid(sent, Map.of(), true);
        List<Line> offered = engine.sayBack(answers);
        List<CheckEngine.StrandLine> offeredStrands = engine.strandLines(answers);
        List<InterestType> leaning = engine.leaning(answers);
        List<InterestFacets.Kept> lines = keptLines(offered, offeredStrands, kept == null ? List.of() : kept);
        if (offered.isEmpty() && offeredStrands.isEmpty() && leaning.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(tx.execute(status -> {
            InterestChecks.Check check = checks.save(userId, engine.bank().version(), leaning);
            List<String> now = facets.replaceKept(userId, lines);
            List<MemoryStore.KeptInterest> items = new ArrayList<>();
            for (InterestFacets.Kept line : lines) {
                items.add(new MemoryStore.KeptInterest(line.text(), line.kind() == null && line.strand() == null));
            }
            memory.keepInterests(userId, items, MemoryStore.INTEREST_CHECK, true);
            return new Saved(check, now);
        }));
    }

    private List<InterestFacets.Kept> keptLines(List<Line> offered, List<CheckEngine.StrandLine> offeredStrands, List<KeptLine> kept) {
        int most = engine.settings().maxLines() + CheckEngine.STRAND_LINES;
        if (kept.size() > most) {
            throw new IllegalArgumentException("A say-back offers at most " + most + " lines.");
        }
        Map<String, Line> byKind = new HashMap<>();
        offered.forEach(l -> byKind.put(l.kind(), l));
        Map<String, CheckEngine.StrandLine> byStrand = new HashMap<>();
        offeredStrands.forEach(l -> byStrand.put(l.strand(), l));
        List<InterestFacets.Kept> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (KeptLine k : kept) {
            if (k == null) {
                throw new IllegalArgumentException("Each line you keep needs a few words.");
            }
            if (k.edited()) {
                String text = InterestFacets.clean(k.text());
                if (text.isEmpty() || k.text().strip().length() > InterestFacets.MAX_CONTENT) {
                    throw new IllegalArgumentException("Each line you keep needs a few words, and at most " + InterestFacets.MAX_CONTENT
                            + " characters.");
                }
                out.add(new InterestFacets.Kept(text, null, null));
                continue;
            }
            Direction direction = Direction.of(k.direction());
            if (k.strand() != null) {
                // Decision 146: a strand line kept as offered or flipped, in the words the rule makes for it
                CheckEngine.StrandLine line = byStrand.get(k.strand());
                if (line == null || direction == null || !seen.add("strand:" + k.strand())) {
                    throw new IllegalArgumentException("A line is not one the say-back offered.");
                }
                out.add(InterestFacets.Kept.ofStrand(CheckEngine.strandLineText(careers.strands(), line.strand(), direction),
                        new Label(direction, line.strength()), line.strand()));
                continue;
            }
            Line line = byKind.get(k.kind());
            if (line == null || direction == null || !seen.add(k.kind())) {
                throw new IllegalArgumentException("A line is not one the say-back offered.");
            }
            WorkKinds.Kind kind = kinds.find(line.kind()).orElseThrow();
            out.add(new InterestFacets.Kept(CheckEngine.lineText(kind, direction), new Label(direction, line.strength()), kind.id()));
        }
        return out;
    }
}
