package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.profile.ProfileService;

/**
 * The three questions an empty conversation offers (item P3). With a profile and recommendations they are built from the
 * student's own: what the first recommended career does, how to show their first skill on a CV, what the second career
 * needs. Without them, or to make up three, they are general questions the knowledge base answers. No model call, and
 * nothing is stored or sent: the student picks one, edits it if they like, and sends it.
 *
 * <p>Everything is read for the one {@code userId} the token carries.
 */
@Component
public class StarterQuestions {

    static final List<String> GENERAL = List.of("What should I put at the top of my CV?",
            "How do I prepare for a job interview?", "How do I start planning my career?");

    private final ProfileService profiles;
    private final StudentContext context;
    private final MemoryStore memory;

    public StarterQuestions(ProfileService profiles, StudentContext context, MemoryStore memory) {
        this.profiles = profiles;
        this.context = context;
        this.memory = memory;
    }

    /** A suggestion waiting for the student, as the keep card shows it. */
    public record Suggested(long id, String kind, String content, String proposal, String replacing) {
    }

    /**
     * "Welcome back" (v2 plan 6.9): the greeting the memory job wrote from the student's kept items and their last conversation;
     * else the fixed one from their latest event (item M3). Null when memory is off for them or there is neither.
     */
    public String welcome(long userId) {
        return memory.welcome(userId).map(MemoryStore.Welcome::greeting)
                .or(() -> memory.latestCareerNote(userId).map(StarterQuestions::welcome)).orElse(null);
    }

    /** The suggestions waiting for the student to keep, oldest first; none when memory is off. */
    public List<Suggested> pending(long userId) {
        if (!memory.enabled(userId)) {
            return List.of();
        }
        List<com.careerguidance.backend.memory.Memory> items = memory.list(userId);
        java.util.Map<Long, String> texts = new java.util.HashMap<>();
        items.forEach(item -> texts.put(item.id(), item.content()));
        return items.reversed().stream().filter(com.careerguidance.backend.memory.Memory::pending)
                .map(item -> new Suggested(item.id(), item.kind().name(), item.content(), item.proposal().name(),
                        item.replaces() == null ? null : texts.get(item.replaces())))
                .toList();
    }

    static String welcome(MemoryStore.CareerNote note) {
        String title = StudentContext.clean(note.careerTitle());
        return switch (note.topic()) {
            case LOOKED_AT -> "Welcome back. Last time you were looking at " + title + ".";
            case CV_REVIEWED -> "Welcome back. Last time you reviewed your CV for " + title + ".";
            case INTERVIEW_PRACTISED -> "Welcome back. Last time you practised an interview for " + title + ".";
        };
    }

    /** The greeting's own questions first, then those built from the profile and recommendations: three at most. */
    public List<String> forUser(long userId) {
        List<String> questions = new ArrayList<>(memory.welcome(userId).map(MemoryStore.Welcome::followUps).orElse(List.of()));
        for (String question : compose(profiles.view(userId).declaredSkills(), context.lastRecommendedCareers(userId))) {
            if (questions.size() >= 3) {
                break;
            }
            if (!questions.contains(question)) {
                questions.add(question);
            }
        }
        return questions.subList(0, Math.min(3, questions.size()));
    }

    /** At most three: a first career, a first skill, a second career, then general questions. */
    static List<String> compose(List<String> skills, List<String> careers) {
        List<String> questions = new ArrayList<>();
        if (!careers.isEmpty()) {
            questions.add("What does " + withArticle(careers.get(0)) + " do?");
        }
        skills.stream().map(StudentContext::clean).filter(skill -> !skill.isEmpty()).findFirst()
                .ifPresent(skill -> questions.add("How do I show " + skill + " on my CV?"));
        if (careers.size() > 1) {
            questions.add("What skills does " + withArticle(careers.get(1)) + " need?");
        }
        for (String general : GENERAL) {
            if (questions.size() >= 3) {
                break;
            }
            questions.add(general);
        }
        return questions.subList(0, Math.min(3, questions.size()));
    }

    private static String withArticle(String title) {
        String cleaned = StudentContext.clean(title);
        boolean vowel = !cleaned.isEmpty() && "aeiou".indexOf(Character.toLowerCase(cleaned.charAt(0))) >= 0;
        return (vowel ? "an " : "a ") + cleaned;
    }
}
