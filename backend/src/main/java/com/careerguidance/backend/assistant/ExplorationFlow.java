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
import com.careerguidance.backend.conversation.MessageView;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.ProfileLimits;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * Exploration for a student who does not know where to start (item G2; where-to-start plan, Phase 2; Decision 83(f)). It no longer
 * opens with a questionnaire. It opens with a <em>triage</em>: one fixed question whose four buttons say what kind of stuck the
 * student is, because an interest test answers only one of them.
 *
 * <ul>
 * <li><b>"I'm not sure how this platform works"</b> sends a fixed question to the grounded chat, which answers from the platform
 *     guide, and the flow is left.</li>
 * <li><b>"I'd like ideas about careers that could suit me"</b> opens the interest check on its own screen. Finishing it, or pressing
 *     Not now there, returns to this conversation and the flow goes on ({@link #afterCheck}) with three questions: an optional one
 *     about what the student enjoys in their own words, the confidence question and the limits question. A thin answer to the first
 *     two gets one follow-up, chosen by rule (Decision 83(g)(7)).</li>
 * <li><b>"I know roughly what I want, but not the next step"</b> is answered by what to do next (the dashboard's rules, {@link WhatNext}),
 *     and the flow is left.</li>
 * <li><b>"I feel stuck or unsure of myself"</b> gets kind fixed wording, four ways on and a pointer to the university's counselling
 *     service.</li>
 * </ul>
 * Anything else the student types at the triage ("Or tell me in your own words") is given back: the flow is left and the message is
 * routed as any other. No part of this makes a model call; the only calls are the grounded chat's, on a student's press.
 *
 * <p>After the third question the platform says the answers back (Decision 83(g)(3)), composed by rule: the kinds of work the
 * student leans towards, from their stored interest result, then their own words. The cards, the buttons and the left-out sentence
 * follow as before, and nothing is saved except on a press of a card. A student who did not take the check gets the ending the
 * exploration had before it: their own words and the sentence about seeing careers.
 *
 * <p>The interest result is read here, by rule, to name two kinds of work in text the platform composes; it is never given to the
 * language model (Decision 83(c)), and the say-back, which holds those names, is marked so that no later prompt carries it
 * ({@link PromptBuilder#WITHHELD}). What limits the student is said back but is no input to a card or to the ranking (Decision 46).
 *
 * <p>The flow's state holds the step only (and whether the check was taken). The answers stay in the messages, each assistant message
 * of the flow recording the step it asked, so that the summary reads them where they are and this flow can find which question each
 * of the student's messages answered.
 */
@Component
public class ExplorationFlow implements Flow {

    static final String NAME = "exploration";

    static final String SKIP = "Skip this question";
    static final String STOP = "Stop exploring";
    static final String RECOMMEND = "Show me my career recommendations";
    private static final Set<String> SKIP_WORDS = Set.of("skip", "pass", "skip this question", "next");
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop exploring");

    // ---- the triage: Decision 83(g)(1), word for word -------------------------------------------------------------------------
    static final String TRIAGE = "Let's find a good place to start. Which of these is closest to where you are?";
    static final String TRIAGE_PLATFORM = "I'm not sure how this platform works";
    static final String TRIAGE_CAREERS = "I'd like ideas about careers that could suit me";
    static final String TRIAGE_NEXT_STEP = "I know roughly what I want, but not the next step";
    static final String TRIAGE_STUCK = "I feel stuck or unsure of myself";
    static final String TRIAGE_OWN_WORDS = "Or tell me in your own words.";

    // ---- the stuck path: Decision 83(g)(4), word for word ---------------------------------------------------------------------
    static final String STUCK = "Thank you for telling me. Being unsure is part of deciding, and it is not a sign that something is "
            + "wrong with you. We can start wherever you like:";
    static final String STUCK_INTERESTS = "Find out what kinds of work interest me";
    static final String STUCK_CONFIDENCE = "Ask how to feel more confident about my choices";
    static final String STUCK_PRESSURE = "Talk about pressure from family or others";
    static final String STUCK_PLATFORM = "Show me how this platform works";
    static final String STUCK_COUNSELLING = "If this is weighing on you beyond careers, and you're feeling low or overwhelmed, please talk "
            + "to your university's counselling service.";

    /**
     * The fixed questions that the buttons above send to the grounded chat (Decision 83(g)(4): "a fixed question to the grounded chat").
     * The decision fixes that they are sent, not their words, which are this build's; each was checked against the knowledge base (a bounded
     * look, 2026-10-22): the platform question clears the threshold at 0.607 and finds the platform guide, the confidence question at 0.700
     * finds the career-capability passages and the family question at 0.639 finds "being part of a family". The confidence and family
     * questions are the higher of two wordings written beforehand; the platform question kept its first wording (another scored 0.614).
     */
    static final String PLATFORM_QUESTION = "How does this platform work?";
    static final String CONFIDENCE_QUESTION = "How do I build confidence about choosing a career?";
    static final String PRESSURE_QUESTION = "How can I cope with family pressure over my career choice?";

    // ---- the three questions: the earlier decisions' words, kept (Decision 83(f)) ----------------------------------------------
    static final String INTERESTS_Q = "What kinds of activities do you enjoy, in class or outside it? Think of anything that makes "
            + "the time pass quickly.";
    static final String CONFIDENCE_Q = "Which subjects or tasks do you feel confident you can do well?";
    static final String LIMITS_Q = "Is anything limiting your choices, such as where you can work, cost, time, or what your family "
            + "hopes for? Say \"nothing\" if not.";

    // ---- the follow-ups to a thin answer: Decision 83(g)(7), word for word -----------------------------------------------------
    static final String SKIP_SHORT = "Skip";
    static final String CONFIDENCE_MORE = "That's fine. Think of a class, project, job, club or task at home that went well. What did you "
            + "do in it?";
    static final String INTERESTS_MORE = "Could you say a bit more? For example, something you lose track of time doing, or a subject "
            + "you'd read about for fun.";

    static final String STOPPED = "No problem, we can stop here. Ask me whenever you want to look at careers again.";
    static final String NOTHING_TO_REFLECT = "I have nothing to work from, since every question was skipped. Tell me a little about "
            + "what you enjoy and I will start again, or ask me for your career recommendations.";

    // ---- the say-back: Decision 83(g)(3), word for word ------------------------------------------------------------------------
    static final String SAY_BACK = "Here is what came out of the interest check and your answers.";
    static final String LEAN_TOWARDS = "The kinds of work you lean towards most are %s.";
    static final String SAID_ENJOY = "What you enjoy, in your own words: ";
    static final String SAID_CONFIDENT = "What you feel confident doing: ";
    static final String SAID_LIMITS = "What limits your choices: ";
    static final String LIMITS_UNCHANGED = ". This does not change which careers are listed; it is yours to weigh when you look at them.";
    static final String SAY_BACK_CLOSING = "Treat this as a starting point for exploring, not a verdict. Careers linked to your interests "
            + "are now on your Recommendations screen, each with the reason it is there.";

    // ---- the ending a student gets who did not take the check (the exploration's own, before Decision 83) -----------------------
    /** Decision 72: the line that opens the student's own words, and the note that follows them when the student named a limit. */
    static final String HEARD = "Here is what you told me, in your own words.";
    static final String LIMITS_NOTE = "What limits your choices does not change which careers are ranked; it is yours to weigh when you "
            + "look at them.";
    /** Decision 69(b): the sentence that follows the student's words as its own paragraph, with no marker, before the cards. */
    static final String TO_SEE_CAREERS = "To see careers ranked from your profile, add what you want to keep below, then press Show me "
            + "my career recommendations.";
    private static final String[] LABELS = {"What you enjoy: ", "What you feel confident doing: ", "What limits your choices: "};

    /** The conversation's goal while the check has been taken in it: the say-back then names the kinds of work it found. */
    static final String CHECKED = "interest-check";

    /** The limits answers that mean there is none ("nothing", "nothings really", "none", "not really", "no limits"). */
    private static final Pattern NOTHING = Pattern.compile("(?:nothings?|none|no|nope|nah|n/a|not\\s+really|no\\s+(?:limits?|constraints?)"
            + "|nothing\\s+limits\\s+(?:me|my\\s+choices))(?:\\s+(?:really|much|at\\s+all|for\\s+now))?", Pattern.CASE_INSENSITIVE);
    /**
     * Answers that say there is nothing to say, beyond "nothing" itself: a thin answer gets one follow-up (Decision 83(g)(7): "empty,
     * 'nothing', 'idk', or two words or fewer"). The two-word rule catches the rest, so these are the longer ones.
     */
    private static final Set<String> NO_ANSWER = Set.of("nothing", "nothing really", "nothing in particular", "idk", "i dont know",
            "i don't know", "dont know", "don't know", "no idea", "not sure", "i am not sure", "i'm not sure", "dunno", "none",
            "n/a", "nope", "no");

    enum Step {
        TRIAGE, OWN_WORDS, OWN_WORDS_MORE, CONFIDENCE, CONFIDENCE_MORE, LIMITS;

        /** A step this version does not have (a conversation begun before it) reads as the triage, which gives any message back. */
        static Step of(String name) {
            try {
                return name == null ? TRIAGE : valueOf(name);
            } catch (IllegalArgumentException e) {
                return TRIAGE;
            }
        }
    }

    /** What the student said to each of the three questions, a follow-up's answer joined to its question's; blank when skipped. */
    record Answers(String ownWords, String confidence, String limits) {

        boolean allBlank() {
            return ownWords.isBlank() && confidence.isBlank() && limits.isBlank();
        }
    }

    private final SkillSuggestions skills;
    private final ProfileService profiles;
    private final RetrievalRules rules;
    private final AssistantTools tools;
    private final InterestResults results;

    public ExplorationFlow(SkillSuggestions skills, ProfileService profiles, RetrievalRules rules, AssistantTools tools,
            InterestResults results) {
        this.skills = skills;
        this.profiles = profiles;
        this.rules = rules;
        this.tools = tools;
        this.results = results;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public boolean ownsPayWords() {
        return true;
    }

    /** The triage, and the state that makes the next message a choice from it or a way out of it. */
    public Reply begin(ConversationState state) {
        List<Map<String, Object>> buttons = List.of(
                NextStep.question(TRIAGE_PLATFORM, PLATFORM_QUESTION).toMap(),
                NextStep.open(NextStep.INTERESTS, TRIAGE_CAREERS, null).toMap(),
                NextStep.say(TRIAGE_NEXT_STEP).toMap(),
                NextStep.say(TRIAGE_STUCK).toMap());
        return fixed(TRIAGE, List.of(), buttons, state.inFlow(NAME, Step.TRIAGE.name(), null), Step.TRIAGE, TRIAGE_OWN_WORDS);
    }

    /**
     * The student came back from the interest check, finished or declined (Decision 83(d)): the flow goes on with the first of its three
     * questions. No message of the student's comes with this, so the reply is the conversation's next message by itself.
     *
     * @param done the check ended with a saved result; if the result is gone by now it counts as declined
     * @throws InterestCheckNotWaitingException when the conversation is not at the triage of an exploration
     */
    public Reply afterCheck(ConversationState state, long userId, boolean done) {
        if (!NAME.equals(state.flow()) || Step.of(state.step()) != Step.TRIAGE) {
            throw new InterestCheckNotWaitingException();
        }
        boolean checked = done && results.find(userId).isPresent();
        String lead = checked ? "Thank you. " : "No problem. ";
        return next(state.inFlow(NAME, Step.OWN_WORDS.name(), checked ? CHECKED : null), lead + INTERESTS_Q, Step.OWN_WORDS,
                choices(SKIP, STOP));
    }

    /** At the triage, anything that is not one of its own choices or a way to stop is given back to be routed as any other message. */
    @Override
    public boolean declines(TurnContext turn) {
        if (Step.of(turn.state().step()) != Step.TRIAGE) {
            return false;
        }
        String key = keyOf(turn.question());
        return !STOP_WORDS.contains(key) && !key.equals(keyOf(TRIAGE_NEXT_STEP)) && !key.equals(keyOf(TRIAGE_STUCK));
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip();
        String key = keyOf(said);
        if (STOP_WORDS.contains(key)) {
            return fixed(STOPPED, List.of(), List.of(), turn.state().leaveFlow(), null, null);
        }
        Step step = Step.of(turn.state().step());
        if (step == Step.TRIAGE) {
            return triage(turn, key);
        }
        boolean skipped = SKIP_WORDS.contains(key);
        String lead = skipped ? "No problem. " : "Thank you. ";
        ConversationState state = turn.state();
        return switch (step) {
            case OWN_WORDS -> !skipped && isThin(said)
                    ? next(state.inFlow(NAME, Step.OWN_WORDS_MORE.name(), state.goal()), INTERESTS_MORE, Step.OWN_WORDS_MORE,
                            choices(SKIP_SHORT))
                    : next(state.inFlow(NAME, Step.CONFIDENCE.name(), state.goal()), lead + CONFIDENCE_Q, Step.CONFIDENCE,
                            choices(SKIP, STOP));
            case OWN_WORDS_MORE -> next(state.inFlow(NAME, Step.CONFIDENCE.name(), state.goal()), lead + CONFIDENCE_Q, Step.CONFIDENCE,
                    choices(SKIP, STOP));
            case CONFIDENCE -> !skipped && isThin(said)
                    ? next(state.inFlow(NAME, Step.CONFIDENCE_MORE.name(), state.goal()), CONFIDENCE_MORE, Step.CONFIDENCE_MORE,
                            choices(SKIP_SHORT))
                    : next(state.inFlow(NAME, Step.LIMITS.name(), state.goal()), lead + LIMITS_Q, Step.LIMITS, choices(SKIP, STOP));
            case CONFIDENCE_MORE -> next(state.inFlow(NAME, Step.LIMITS.name(), state.goal()), lead + LIMITS_Q, Step.LIMITS,
                    choices(SKIP, STOP));
            case LIMITS -> reflect(turn, said, skipped);
            case TRIAGE -> throw new IllegalStateException("handled above");
        };
    }

    /** The two choices of the triage that are the flow's own; every other message was given back. */
    private Reply triage(TurnContext turn, String key) {
        if (key.equals(keyOf(TRIAGE_NEXT_STEP))) {
            // "I know roughly what I want, but not the next step": what to do next, by rule, and the exploration is left unfinished
            TurnContext left = turn.withState(turn.state().abandonFlow());
            return tools.whatNext(left).withState(left.state());
        }
        List<Map<String, Object>> buttons = List.of(
                NextStep.open(NextStep.INTERESTS, STUCK_INTERESTS, null).toMap(),
                NextStep.question(STUCK_CONFIDENCE, CONFIDENCE_QUESTION).toMap(),
                NextStep.question(STUCK_PRESSURE, PRESSURE_QUESTION).toMap(),
                NextStep.question(STUCK_PLATFORM, PLATFORM_QUESTION).toMap());
        // still at the triage: the first button opens the check, which returns here, and the others leave through the grounded chat
        return fixed(STUCK, List.of(), buttons, turn.state().inFlow(NAME, Step.TRIAGE.name(), null), Step.TRIAGE, STUCK_COUNSELLING);
    }

    /**
     * Whether an answer is too thin to build on and gets one follow-up (Decision 83(g)(7)): nothing in it, "nothing" or "idk" and the like,
     * or two words or fewer. A skipped question is not thin: the student chose not to answer.
     */
    static boolean isThin(String answer) {
        String text = answer == null ? "" : answer.strip();
        String key = keyOf(text);
        return key.isEmpty() || NO_ANSWER.contains(key) || text.split("\\s+").length <= 2;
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
     * The student's own words about what they enjoy, minus what they do not want, cut at a word to the profile's cap (Decision 73;
     * Decision 83(f): the note is drawn from the own-words answer, since the question about what a career should give is gone). Null
     * if there is nothing to keep or the profile already holds exactly this note.
     */
    static String aspirationFrom(String ownWords, String saved) {
        String note = SkillSuggestions.withoutWhatIsNotWanted(ownWords.strip());
        if (note.length() > ProfileLimits.MAX_ASPIRATION_LENGTH) {
            int cut = note.lastIndexOf(' ', ProfileLimits.MAX_ASPIRATION_LENGTH);
            note = note.substring(0, cut > 0 ? cut : ProfileLimits.MAX_ASPIRATION_LENGTH).replaceAll("[\\p{Punct}\\s]+$", "");
        }
        return note.isBlank() || note.equalsIgnoreCase(saved == null ? "" : saved.strip()) ? null : note;
    }

    private static <T> List<T> first(List<T> list, int room) {
        return list.subList(0, Math.min(list.size(), Math.max(room, 0)));
    }

    /**
     * The third answer is in. The answers are said back (Decision 83(g)(3)) and the cards, the buttons and the sentence the platform adds
     * follow. A skipped question has no line.
     */
    private Reply reflect(TurnContext turn, String lastAnswer, boolean lastSkipped) {
        Answers answers = answersOf(turn.history(), lastSkipped || isNothing(lastAnswer) ? "" : lastAnswer);
        ConversationState after = turn.state().leaveFlow();
        InterestResults.Result result = CHECKED.equals(turn.state().goal()) ? results.find(turn.userId()).orElse(null) : null;
        if (result == null && answers.allBlank()) {
            return fixed(NOTHING_TO_REFLECT, List.of(), choices(RECOMMEND), after, null, null);
        }
        // The cards read the own-words answer (interests) and the confidence answer (skills), never the limits answer: what limits the
        // student, and anything they say they do not want, is no input to a card or to the ranking (Decision 46).
        List<Card> cards = new ArrayList<>();
        ProfileView profile = profiles.view(turn.userId());
        List<String> haveInterests = profile.interests().stream().map(i -> i.toLowerCase(Locale.ROOT)).toList();
        List<String> interests = new ArrayList<>();
        for (String phrase : SkillSuggestions.interestPhrases(answers.ownWords(), ProfileLimits.MAX_INTEREST_LENGTH)) {
            if (!haveInterests.contains(phrase.toLowerCase(Locale.ROOT)) && interests.stream().noneMatch(phrase::equalsIgnoreCase)) {
                interests.add(phrase);
            }
        }
        List<String> offeredInterests = first(interests, ProfileLimits.MAX_INTERESTS - profile.interests().size());
        if (!offeredInterests.isEmpty()) {
            cards.add(Proposals.interests(offeredInterests));
        }
        List<String> named = answers.confidence().isBlank() ? List.of()
                : skills.candidates(answers.confidence(), profile.declaredSkills(), true);
        List<String> offered = first(named, ProfileLimits.MAX_SKILLS - profile.declaredSkills().size());
        if (!offered.isEmpty()) {
            cards.add(Proposals.skills(offered));
        }
        String note = aspirationFrom(answers.ownWords(), profile.aspiration());
        if (note != null) {
            cards.add(Proposals.aspiration(note));
        }
        // the note has its own place on the profile, so it is never a suggestion that did not fit
        int notOffered = interests.size() - offeredInterests.size() + named.size() - offered.size();
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("covered", true);
        more.put("flow", NAME);
        if (result != null) {
            // the say-back names kinds of work taken from the interest result, which the language model never reads (Decision 83(c))
            more.put(PromptBuilder.WITHHELD, true);
        }
        if (!cards.isEmpty()) {
            more.put("cards", cards.stream().map(Card::toMap).toList());
        }
        List<Map<String, Object>> buttons = new ArrayList<>(choices(RECOMMEND));
        buttons.add(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap());
        more.put("actions", buttons);
        String notice = notOffered > 0 ? "\n\n" + leftOut(notOffered) : "";
        // the sentence about the cards sits last in the ending a student gets who did not take the check, and after the say-back otherwise
        String text = result == null ? currentEnding(answers, notice) : sayBack(result, answers) + notice;
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), more, after);
    }

    /** Decision 83(g)(3), for a student whose check gave a result: the kinds of work they lean towards, then their own words. */
    private static String sayBack(InterestResults.Result result, Answers answers) {
        StringBuilder text = new StringBuilder(SAY_BACK);
        List<String> types = InterestScoring.leaning(result.scores()).stream().map(InterestType::label).toList();
        text.append('\n').append(LEAN_TOWARDS.formatted(types.size() == 2 ? types.get(0) + " and " + types.get(1)
                : types.get(0) + ", " + types.get(1) + " and " + types.get(2)));
        if (!answers.ownWords().isBlank()) {
            text.append('\n').append(SAID_ENJOY).append(CvCoachingFlow.scrub(answers.ownWords()));
        }
        if (!answers.confidence().isBlank()) {
            text.append('\n').append(SAID_CONFIDENT).append(CvCoachingFlow.scrub(answers.confidence()));
        }
        if (!answers.limits().isBlank()) {
            text.append('\n').append(SAID_LIMITS).append(CvCoachingFlow.scrub(answers.limits()).replaceAll("[\\p{Punct}\\s]+$", ""))
                    .append(LIMITS_UNCHANGED);
        }
        return text.append("\n\n").append(SAY_BACK_CLOSING).toString();
    }

    /** The ending the exploration had before the check (Decisions 72 and 83(f)): the student's words, and the sentence about careers. */
    private static String currentEnding(Answers answers, String notice) {
        StringBuilder heard = new StringBuilder(HEARD);
        String[] words = {answers.ownWords(), answers.confidence(), answers.limits()};
        for (int i = 0; i < words.length; i++) {
            if (!words[i].isBlank()) {
                heard.append('\n').append(LABELS[i]).append(CvCoachingFlow.scrub(words[i]));
            }
        }
        if (!answers.limits().isBlank()) {
            heard.append("\n\n").append(LIMITS_NOTE);
        }
        return heard.append(notice).append("\n\n").append(TO_SEE_CAREERS).toString();
    }

    /**
     * What the student said to each question, found in the conversation: every assistant message of the flow records the step it asked,
     * so the student message that follows it answers that step, and a follow-up's answer is joined to the answer it followed. Only the
     * latest run counts (after the last triage). A skip is an empty answer. {@code limits} is the answer just given.
     */
    static Answers answersOf(List<Message> history, String limits) {
        int start = -1;
        for (int i = history.size() - 1; i >= 0; i--) {
            if (Step.TRIAGE.name().equals(stepOf(history.get(i)))) {
                start = i;
                break;
            }
        }
        List<String> own = new ArrayList<>();
        List<String> confidence = new ArrayList<>();
        Step asked = null;
        for (int i = start + 1; i < history.size() && start >= 0; i++) {
            Message message = history.get(i);
            if (message.getSender() == Message.Sender.ASSISTANT) {
                String step = stepOf(message);
                asked = step == null ? asked : Step.of(step);
            } else if (asked != null) {
                String text = message.getContent().strip();
                String answer = SKIP_WORDS.contains(keyOf(text)) ? "" : text;
                switch (asked) {
                    case OWN_WORDS, OWN_WORDS_MORE -> own.add(answer);
                    case CONFIDENCE, CONFIDENCE_MORE -> confidence.add(answer);
                    default -> {
                    }
                }
            }
        }
        return new Answers(joined(own), joined(confidence), limits);
    }

    private static String stepOf(Message message) {
        if (message.getSender() != Message.Sender.ASSISTANT || message.getMeta() == null || !NAME.equals(message.getMeta().get("flow"))) {
            return null;
        }
        return message.getMeta().get("step") instanceof String step ? step : null;
    }

    /** An answer and its follow-up's, read as one: the non-blank ones, a full stop between. */
    private static String joined(List<String> parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (!part.isBlank()) {
                if (!text.isEmpty()) {
                    String earlier = text.toString().replaceAll("[.!?\\s]+$", "");
                    text.setLength(0);
                    text.append(earlier).append(". ");
                }
                text.append(part.strip());
            }
        }
        return text.toString();
    }

    private static String keyOf(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
    }

    private Reply next(ConversationState state, String text, Step step, List<Map<String, Object>> buttons) {
        return fixed(text, List.of(), buttons, state, step, null);
    }

    private static List<Map<String, Object>> choices(String... words) {
        List<Map<String, Object>> buttons = new ArrayList<>();
        for (String word : words) {
            buttons.add(NextStep.say(word).toMap());
        }
        return buttons;
    }

    /**
     * @param step the step this message asks, recorded with it so that the student's answer to it can be found; null for an ending
     * @param afterActions a line that goes below the buttons, or null
     */
    private Reply fixed(String text, List<Card> cards, List<Map<String, Object>> actions, ConversationState state, Step step,
            String afterActions) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        if (step != null) {
            meta.put("step", step.name());
        }
        if (!cards.isEmpty()) {
            meta.put("cards", cards.stream().map(Card::toMap).toList());
        }
        meta.put("actions", actions);
        if (afterActions != null) {
            meta.put(MessageView.AFTER_ACTIONS, afterActions);
        }
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
