package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.ProfileLimits;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * Exploration for a student who does not know what they want (item G2). It follows Social Cognitive Career Theory, the lens
 * Chapter 2 uses: what the student enjoys (interests), what they feel able to do (self-efficacy), what they hope a career
 * will give them (outcome expectations), and what limits their choices (constraints). The four questions are fixed and make no
 * model call.
 *
 * <p>After the fourth answer the platform says the answers back in the student's own words, composed by rule with no model call
 * (Decision 72, replacing the grounded reflection of Decision 69(b), whose text read as theory labels and advice nobody had asked
 * for: W3, 2026-10-20). Then, as before, it adds the interests card read from the first and third answers, a skills card read from
 * the confidence answer, the buttons, and one fixed sentence that says how to see careers ranked from the profile. What limits the
 * student is said back but is no input to a card or to the ranking (Decision 46). Nothing is saved except on the student's press of
 * a card. The {@code app.assistant.exploration.sections} setting is no longer read; it stays for a model reflection to return to.
 *
 * <p>The flow's state holds the step only. The answers stay in the messages, where the summary reads them.
 */
@Component
public class ExplorationFlow implements Flow {

    static final String NAME = "exploration";

    static final String SKIP = "Skip this question";
    static final String STOP = "Stop exploring";
    static final String RECOMMEND = "Show me my career recommendations";
    private static final Set<String> SKIP_WORDS = Set.of("skip", "pass", "skip this question", "next");
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop exploring");

    static final String INTERESTS_Q = "What kinds of activities do you enjoy, in class or outside it? Think of anything that makes "
            + "the time pass quickly.";
    static final String CONFIDENCE_Q = "Which subjects or tasks do you feel confident you can do well?";
    static final String EXPECTATIONS_Q = "What would you want a career to give you? For example a way to help people, a steady "
            + "income, creativity, a challenge, or time for other things.";
    static final String LIMITS_Q = "Is anything limiting your choices, such as where you can work, cost, time, or what your family "
            + "hopes for? Say \"nothing\" if not.";

    static final String OPENING = "Not sure what you want to do? That is very common, and this is for it. I will ask four short "
            + "questions, then say it back to you in your own words and pick out interests and skills you can add to your profile, "
            + "so you can look at careers from there. You can skip a question or stop whenever you like. " + INTERESTS_Q;
    static final String STOPPED = "No problem, we can stop here. Ask me whenever you want to look at careers again.";
    static final String NOTHING_TO_REFLECT = "I have nothing to work from, since every question was skipped. Tell me a little about "
            + "what you enjoy and I will start again, or ask me for your career recommendations.";

    /** Decision 72: the line that opens the student's own words, and the note that follows them when the student named a limit. */
    static final String HEARD = "Here is what you told me, in your own words.";
    static final String LIMITS_NOTE = "What limits your choices does not change which careers are ranked; it is yours to weigh when you "
            + "look at them.";

    /** Decision 69(b): the sentence that follows the student's words as its own paragraph, with no marker, before the cards. */
    static final String TO_SEE_CAREERS = "To see careers ranked from your profile, add what you want to keep below, then press Show me "
            + "my career recommendations.";

    /** The limits answers that mean there is none ("nothing", "nothings really", "none", "not really", "no limits"). */
    private static final Pattern NOTHING = Pattern.compile("(?:nothings?|none|no|nope|nah|n/a|not\\s+really|no\\s+(?:limits?|constraints?)"
            + "|nothing\\s+limits\\s+(?:me|my\\s+choices))(?:\\s+(?:really|much|at\\s+all|for\\s+now))?", Pattern.CASE_INSENSITIVE);
    /**
     * What the third question itself gives as examples ("a way to help people, a steady income, creativity, a challenge"): an answer
     * that echoes one is what the student wants from a career, not an interest, so it is not offered as one.
     */
    private static final Pattern EXAMPLES_OF_THE_QUESTION = Pattern.compile("\\b(?:income|salary|money|pay|creativity|challenge)\\b"
            + "|\\bhelp(?:ing)?\\s+(?:other\\s+)?people\\b|\\btime\\s+for\\b", Pattern.CASE_INSENSITIVE);

    private static final String[] LABELS = {"What you enjoy: ", "What you feel confident doing: ", "What you want a career to give you: ",
            "What limits your choices: "};

    enum Step {
        INTERESTS, CONFIDENCE, EXPECTATIONS, LIMITS;

        static Step of(String name) {
            try {
                return name == null ? INTERESTS : valueOf(name);
            } catch (IllegalArgumentException e) {
                return INTERESTS;
            }
        }
    }

    private final SkillSuggestions skills;
    private final ProfileService profiles;
    private final RetrievalRules rules;

    public ExplorationFlow(SkillSuggestions skills, ProfileService profiles, RetrievalRules rules) {
        this.skills = skills;
        this.profiles = profiles;
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public boolean ownsPayWords() {
        return true;
    }

    /** The first question, and the state that makes the next message its answer. */
    public Reply begin(ConversationState state) {
        return fixed(OPENING, List.of(), choices(SKIP, STOP), state.inFlow(NAME, Step.INTERESTS.name(), null));
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip();
        String key = said.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
        if (STOP_WORDS.contains(key)) {
            return fixed(STOPPED, List.of(), List.of(), turn.state().leaveFlow());
        }
        Step step = Step.of(turn.state().step());
        String lead = SKIP_WORDS.contains(key) ? "No problem. " : "Thank you. ";
        return switch (step) {
            case INTERESTS -> next(turn, lead + CONFIDENCE_Q, Step.CONFIDENCE);
            case CONFIDENCE -> next(turn, lead + EXPECTATIONS_Q, Step.EXPECTATIONS);
            case EXPECTATIONS -> next(turn, lead + LIMITS_Q, Step.LIMITS);
            case LIMITS -> reflect(turn, said, SKIP_WORDS.contains(key));
        };
    }

    /**
     * Whether an answer to the limits question says there is nothing limiting the student ("nothing", "nothings really."). Such an
     * answer is no answer to reflect on: W3 (2026-10-20) showed a "nothing" given a passage and a reflection about household
     * responsibilities. A blank answer is not "nothing" here; it is a skip.
     */
    static boolean isNothing(String answer) {
        return NOTHING.matcher(answer.strip().replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "")).matches();
    }

    /**
     * The sentence that says how many suggestions the profile had no room for, so the student is not left to wonder why a card
     * is shorter than what they said (W3), and what to do about it. Decision 83(g)(7) words it in the student's terms, replacing
     * Decision 70(f)'s, which Muiyuro's transcript showed meant nothing to a student. The caps are the profile's own
     * ({@link ProfileLimits}).
     */
    static String leftOut(int count) {
        return "Your profile already holds as many as it can (" + ProfileLimits.MAX_INTERESTS + " interests and "
                + ProfileLimits.MAX_SKILLS + " skills), so I couldn't offer " + count + " of these. To add them, remove some on "
                + "your Profile screen first.";
    }

    /**
     * The student's own words from the first and third answers, minus what they do not want, in the order asked, cut at a word to the
     * profile's cap (Decision 73). Never the limits answer or the confidence answer. Null if there is nothing to keep or the profile
     * already holds exactly this note.
     */
    static String aspirationFrom(List<String> answers, String saved) {
        String note = SkillSuggestions.withoutWhatIsNotWanted(String.join(". ", answers.get(0), answers.get(2)).strip());
        if (note.length() > ProfileLimits.MAX_ASPIRATION_LENGTH) {
            int cut = note.lastIndexOf(' ', ProfileLimits.MAX_ASPIRATION_LENGTH);
            note = note.substring(0, cut > 0 ? cut : ProfileLimits.MAX_ASPIRATION_LENGTH).replaceAll("[\\p{Punct}\\s]+$", "");
        }
        return note.isBlank() || note.equalsIgnoreCase(saved == null ? "" : saved.strip()) ? null : note;
    }

    private static <T> List<T> first(List<T> list, int room) {
        return list.subList(0, Math.min(list.size(), Math.max(room, 0)));
    }

    private Reply next(TurnContext turn, String text, Step step) {
        return fixed(text, List.of(), choices(SKIP, STOP), turn.state().inFlow(NAME, step.name(), null));
    }

    /**
     * The fourth answer is in. The student's answers are said back in their own words (a skipped question has no line), and the
     * cards, the buttons and the sentence the platform adds follow.
     */
    private Reply reflect(TurnContext turn, String lastAnswer, boolean lastSkipped) {
        List<String> answers = answers(turn.history(), Step.LIMITS.ordinal());
        answers.add(lastSkipped || isNothing(lastAnswer) ? "" : lastAnswer);
        ConversationState after = turn.state().leaveFlow();
        if (answers.stream().allMatch(String::isBlank)) {
            return fixed(NOTHING_TO_REFLECT, List.of(), choices(RECOMMEND), after);
        }
        StringBuilder heard = new StringBuilder(HEARD);
        for (int i = 0; i < Math.min(LABELS.length, answers.size()); i++) {
            if (!answers.get(i).isBlank()) {
                heard.append('\n').append(LABELS[i]).append(CvCoachingFlow.scrub(answers.get(i)));
            }
        }
        if (!answers.get(3).isBlank()) {
            heard.append("\n\n").append(LIMITS_NOTE);
        }

        // The cards read the first and third answers (interests) and the second (skills), never the fourth: what limits the
        // student, and anything they say they do not want, is no input to a card or to the ranking (Decision 46).
        List<Card> cards = new ArrayList<>();
        ProfileView profile = profiles.view(turn.userId());
        List<String> haveInterests = profile.interests().stream().map(i -> i.toLowerCase(Locale.ROOT)).toList();
        List<String> interests = new ArrayList<>();
        List<String> said = new ArrayList<>(SkillSuggestions.interestPhrases(answers.get(0), ProfileLimits.MAX_INTEREST_LENGTH));
        said.addAll(SkillSuggestions.interestPhrases(answers.get(2), ProfileLimits.MAX_INTEREST_LENGTH, EXAMPLES_OF_THE_QUESTION));
        for (String phrase : said) {
            if (!haveInterests.contains(phrase.toLowerCase(Locale.ROOT)) && interests.stream().noneMatch(phrase::equalsIgnoreCase)) {
                interests.add(phrase);
            }
        }
        List<String> offeredInterests = first(interests, ProfileLimits.MAX_INTERESTS - profile.interests().size());
        if (!offeredInterests.isEmpty()) {
            cards.add(Proposals.interests(offeredInterests));
        }
        List<String> named = answers.get(1).isBlank() ? List.of() : skills.candidates(answers.get(1), profile.declaredSkills(), true);
        List<String> offered = first(named, ProfileLimits.MAX_SKILLS - profile.declaredSkills().size());
        if (!offered.isEmpty()) {
            cards.add(Proposals.skills(offered));
        }
        String note = aspirationFrom(answers, profile.aspiration());
        if (note != null) {
            cards.add(Proposals.aspiration(note));
        }
        // the note has its own place on the profile, so it is never a suggestion that did not fit
        int notOffered = interests.size() - offeredInterests.size() + named.size() - offered.size();
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("covered", true);
        more.put("flow", NAME);
        if (!cards.isEmpty()) {
            more.put("cards", cards.stream().map(Card::toMap).toList());
        }
        List<Map<String, Object>> buttons = new ArrayList<>(choices(RECOMMEND));
        buttons.add(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap());
        more.put("actions", buttons);
        String notice = notOffered > 0 ? "\n\n" + leftOut(notOffered) : "";
        return new Reply(heard + notice + "\n\n" + TO_SEE_CAREERS, new Grounding(rules.kbVersion(), List.of()), more, after);
    }

    /**
     * The student's answers to the earlier steps, oldest first: the last {@code count} messages of theirs before this one. A
     * skipped question is an empty answer.
     */
    static List<String> answers(List<Message> history, int count) {
        List<String> found = new ArrayList<>();
        for (int i = history.size() - 1; i >= 0 && found.size() < count; i--) {
            if (history.get(i).getSender() == Message.Sender.STUDENT) {
                String text = history.get(i).getContent().strip();
                String key = text.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
                found.add(0, SKIP_WORDS.contains(key) ? "" : text);
            }
        }
        return found;
    }

    private static List<Map<String, Object>> choices(String... words) {
        List<Map<String, Object>> buttons = new ArrayList<>();
        for (String word : words) {
            buttons.add(NextStep.say(word).toMap());
        }
        return buttons;
    }

    private Reply fixed(String text, List<Card> cards, List<Map<String, Object>> actions, ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        if (!cards.isEmpty()) {
            meta.put("cards", cards.stream().map(Card::toMap).toList());
        }
        meta.put("actions", actions);
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
