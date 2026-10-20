package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.ProfileLimits;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * Conversational onboarding (item G1): the profile built by answering a few questions in the chat instead of filling in the
 * form. It asks for the programme, then skills, interests and route preferences, one question at a time. It makes no model
 * call, so a turn costs milliseconds.
 *
 * <p>Nothing is saved by the flow. Each answer comes back as a card that offers the change (programme, skills, interests,
 * route preferences); the student presses Add, and the screen saves it through the Profile endpoint, so FR-02's caps and
 * messages apply. The student can skip a question or stop at any time, and the Profile form stays as the alternative. The
 * flow's state holds the step only; what the student typed stays in the messages, as in any conversation.
 */
@Component
public class OnboardingFlow implements Flow {

    static final String NAME = "onboarding";

    static final String SKIP = "Skip this question";
    static final String STOP = "Stop setting up my profile";
    static final String RECOMMEND = "Show me my career recommendations";
    private static final Set<String> SKIP_WORDS = Set.of("skip", "pass", "skip this question", "next");
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop setting up my profile");

    static final String PROGRAMME_Q = "Which degree programme are you studying?";
    static final String SKILLS_Q = "What are you good at? Name a few skills or subjects, separated by commas.";
    static final String INTERESTS_Q = "What do you enjoy? Name a few interests, separated by commas.";
    static final String ROUTES_Q = "Last question: would you like to avoid a compulsory internship or pupillage, extra professional "
            + "exams, both, or neither?";

    static final String OPENING = "Let's set up your profile, one question at a time. Nothing is saved until you press Add on a "
            + "card, and you can skip a question or stop whenever you like. " + PROGRAMME_Q;
    static final String TOO_LONG = "That is longer than a programme name can be (at most " + ProfileLimits.MAX_PROGRAMME_LENGTH
            + " characters). Please give just the name of the programme.";
    static final String NO_SKILLS = "I couldn't pick any skills out of that. Name a few, separated by commas, or skip this question.";
    static final String NO_INTERESTS = "I couldn't pick any interests out of that. Name a few, separated by commas, or skip this question.";
    static final String NO_ROUTES = "Please choose one: avoid internships, avoid exams, both, or neither.";
    static final String STOPPED = "No problem, we can stop here. You can finish your profile on the Profile screen, or ask me to set "
            + "it up again whenever you like.";
    static final String FINISHED = "That's everything I need. Press Add on any card you haven't yet, then ask me for your career "
            + "recommendations.";

    private static final Map<String, String> ROUTE_LABELS = Map.of(
            "avoid-internship", "avoid a compulsory internship or pupillage",
            "avoid-exam", "avoid extra professional or licensure exams");

    enum Step {
        PROGRAMME, SKILLS, INTERESTS, ROUTES;

        static Step of(String name) {
            try {
                return name == null ? PROGRAMME : valueOf(name);
            } catch (IllegalArgumentException e) {
                return PROGRAMME;
            }
        }
    }

    private final SkillSuggestions skills;
    private final ProfileService profiles;
    private final RetrievalRules rules;

    public OnboardingFlow(SkillSuggestions skills, ProfileService profiles, RetrievalRules rules) {
        this.skills = skills;
        this.profiles = profiles;
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** The first question, and the state that makes the next message its answer. */
    public Reply begin(ConversationState state) {
        return reply(OPENING, List.of(), choices(SKIP, STOP), state.inFlow(NAME, Step.PROGRAMME.name(), null));
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip();
        String key = said.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
        if (STOP_WORDS.contains(key)) {
            return reply(STOPPED, List.of(), List.of(), turn.state().leaveFlow());
        }
        boolean skip = SKIP_WORDS.contains(key);
        ProfileView profile = profiles.view(turn.userId());
        return switch (Step.of(turn.state().step())) {
            case PROGRAMME -> programme(turn, said, skip);
            case SKILLS -> skillsStep(turn, said, skip, profile);
            case INTERESTS -> interests(turn, said, skip, profile);
            case ROUTES -> routes(turn, key, skip);
        };
    }

    private Reply programme(TurnContext turn, String said, boolean skip) {
        List<Card> cards = new ArrayList<>();
        String lead = "No problem. ";
        if (!skip) {
            String programme = said.replaceAll("\\s+", " ");
            if (programme.length() > ProfileLimits.MAX_PROGRAMME_LENGTH) {
                return reply(TOO_LONG, List.of(), choices(SKIP, STOP), turn.state());
            }
            cards.add(Proposals.programme(programme));
            lead = "Thanks. ";
        }
        return reply(lead + SKILLS_Q, cards, choices(SKIP, STOP), turn.state().inFlow(NAME, Step.SKILLS.name(), null));
    }

    private Reply skillsStep(TurnContext turn, String said, boolean skip, ProfileView profile) {
        List<Card> cards = new ArrayList<>();
        String lead = "No problem. ";
        if (!skip) {
            // what the student typed stays beside the nearest skill of the dataset (Decision 70(d)), cut to the room left
            List<String> named = skills.candidates(said, profile.declaredSkills(), true);
            int room = Math.max(ProfileLimits.MAX_SKILLS - profile.declaredSkills().size(), 0);
            List<String> offered = named.subList(0, Math.min(named.size(), room));
            if (offered.isEmpty()) {
                return reply(NO_SKILLS, List.of(), choices(SKIP, STOP), turn.state());
            }
            cards.add(Proposals.skills(offered));
            lead = "Here is what I took as your skills. ";
        }
        return reply(lead + INTERESTS_Q, cards, choices(SKIP, STOP), turn.state().inFlow(NAME, Step.INTERESTS.name(), null));
    }

    private Reply interests(TurnContext turn, String said, boolean skip, ProfileView profile) {
        List<Card> cards = new ArrayList<>();
        String lead = "No problem. ";
        if (!skip) {
            int room = ProfileLimits.MAX_INTERESTS - profile.interests().size();
            List<String> have = profile.interests().stream().map(i -> i.toLowerCase(Locale.ROOT)).toList();
            List<String> offered = SkillSuggestions.interestPhrases(said, ProfileLimits.MAX_INTEREST_LENGTH).stream()
                    .filter(i -> !have.contains(i.toLowerCase(Locale.ROOT))).limit(Math.max(room, 0)).toList();
            if (offered.isEmpty()) {
                return reply(NO_INTERESTS, List.of(), choices(SKIP, STOP), turn.state());
            }
            cards.add(Proposals.interests(offered));
            lead = "Here is what I took as your interests. ";
        }
        return reply(lead + ROUTES_Q, cards, choices("Avoid internships", "Avoid exams", "Both", "Neither", SKIP, STOP),
                turn.state().inFlow(NAME, Step.ROUTES.name(), null));
    }

    private Reply routes(TurnContext turn, String key, boolean skip) {
        List<Card> cards = new ArrayList<>();
        if (!skip) {
            boolean both = key.contains("both");
            boolean neither = key.startsWith("neither") || key.equals("none") || key.equals("no");
            boolean internship = both || key.contains("intern") || key.contains("pupil");
            boolean exam = both || key.contains("exam");
            if (!neither && !internship && !exam) {
                return reply(NO_ROUTES, List.of(), choices("Avoid internships", "Avoid exams", "Both", "Neither", SKIP, STOP),
                        turn.state());
            }
            List<String> ids = new ArrayList<>();
            if (!neither && internship) {
                ids.add("avoid-internship");
            }
            if (!neither && exam) {
                ids.add("avoid-exam");
            }
            if (!ids.isEmpty()) {
                cards.add(Proposals.routes(ids, ids.stream().map(ROUTE_LABELS::get).toList()));
            }
        }
        List<Map<String, Object>> next = new ArrayList<>();
        next.add(NextStep.say(RECOMMEND).toMap());
        next.add(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap());
        return reply(FINISHED, cards, next, turn.state().leaveFlow());
    }

    // ---- replies ---------------------------------------------------------------------------------------------------------

    private static List<Map<String, Object>> choices(String... words) {
        List<Map<String, Object>> buttons = new ArrayList<>();
        for (String word : words) {
            buttons.add(NextStep.say(word).toMap());
        }
        return buttons;
    }

    /** A reply the platform wrote: no model, an empty grounding record, the cards and the buttons it chose. */
    private Reply reply(String text, List<Card> cards, List<Map<String, Object>> actions, ConversationState state) {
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
