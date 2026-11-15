package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;

import com.careerguidance.backend.assistant.StudentContext;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * What the model's questions are written from about one student (Decision 152): the student block the assistant reads, at a budget of
 * about 700 tokens instead of a conversation's 400, and beside it their aspiration, what they bring, and, while their memory is on, the
 * interests, strengths and goals the assistant remembers. Never their name, email or record, and nothing they have not kept: a memory
 * item the student deleted is gone, and memory switched off gives none.
 *
 * <p>It also names the items a question may build on ({@code focus}: interests, lines kept as enjoyed, strengths, goals, the
 * aspiration) and keeps one text of everything the student wrote ({@code corpus}), against which the phrases a question says it
 * builds on are checked: a question that cannot quote the student is not specific to them.
 */
public class CheckMaterial {

    /** What one student's questions are written from. {@code student} is the text for the prompt; null when there is nothing. */
    public record Material(String student, List<String> focus, String corpus) {

        public static final Material NONE = new Material(null, List.of(), "");
    }

    static final int BLOCK_TOKENS = 700;
    static final int EXTRA_TOKENS = 420;
    static final int MAX_FOCUS = 30;
    private static final double TOKENS_PER_WORD = 1.7;

    private final ObjectProvider<StudentContext> context;
    private final ProfileService profiles;
    private final InterestFacets facets;
    private final MemoryStore memory;
    private final StudentPicture picture;

    public CheckMaterial(ObjectProvider<StudentContext> context, ProfileService profiles, InterestFacets facets, MemoryStore memory,
            StudentPicture picture) {
        this.context = context;
        this.profiles = profiles;
        this.facets = facets;
        this.memory = memory;
        this.picture = picture;
    }

    public Material of(long userId) {
        StudentContext students = context.getIfAvailable();
        String block = students == null ? null : students.blockFor(userId, BLOCK_TOKENS);
        ProfileView profile = profiles.view(userId);
        Set<String> focus = new LinkedHashSet<>();
        List<String> corpus = new ArrayList<>();
        if (block != null) {
            corpus.add(block);
        }
        for (String interest : profile.interests()) {
            String text = MemoryStore.clean(interest, 80);
            if (!text.isEmpty()) {
                focus.add(text);
            }
        }
        String aspiration = profile.aspiration() == null ? "" : MemoryStore.clean(profile.aspiration(), 160);
        List<String> kept = facets.forPrompt(userId);
        for (String line : kept) {
            String text = MemoryStore.clean(line, 160);
            corpus.add(text);
            // a line kept as enjoyed is something to build on; one kept as avoided is not
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.startsWith("would enjoy:")) {
                focus.add(text.substring("would enjoy:".length()).strip());
            }
        }
        List<String> remembered = new ArrayList<>();
        for (Memory item : memory.usable(userId)) {
            Memory.Kind kind = item.kind();
            if (kind != Memory.Kind.INTEREST && kind != Memory.Kind.STRENGTH && kind != Memory.Kind.GOAL && kind != Memory.Kind.DECISION) {
                continue;
            }
            String text = MemoryStore.clean(item.content(), 120);
            if (text.isEmpty() || remembered.size() >= 10) {
                continue;
            }
            remembered.add(kind.label() + ": " + text);
            corpus.add(text);
            if (kind != Memory.Kind.DECISION) {
                focus.add(text);
            }
        }
        if (!aspiration.isEmpty()) {
            focus.add(aspiration);
            corpus.add(aspiration);
        }
        List<String> brings = new ArrayList<>();
        for (StudentPicture.Entry e : picture.current(userId).entries()) {
            if (e.type() == StudentPicture.Type.FACT && e.value() != null && brings.size() < 8) {
                String text = MemoryStore.clean(e.value(), 100);
                if (!text.isEmpty()) {
                    brings.add(text);
                    corpus.add(text);
                }
            }
        }
        List<String> parts = new ArrayList<>();
        if (block != null) {
            parts.add(block);
        }
        int[] spent = {0};
        extra(parts, spent, "Their aspiration: ", aspiration.isEmpty() ? List.of() : List.of(aspiration));
        extra(parts, spent, "What they bring: ", brings);
        extra(parts, spent, "What the assistant remembers about them: ", remembered);
        List<String> items = new ArrayList<>(focus).subList(0, Math.min(MAX_FOCUS, focus.size()));
        focus.forEach(corpus::add);
        String student = parts.isEmpty() ? null : String.join(" ", parts);
        if (student == null && items.isEmpty() && corpus.isEmpty()) {
            return Material.NONE;
        }
        return new Material(student, List.copyOf(items), String.join("\n", corpus));
    }

    /** Adds "label item; item." with as many items as the extras' budget still allows. */
    private static void extra(List<String> parts, int[] spent, String label, List<String> items) {
        for (int count = items.size(); count > 0; count--) {
            String candidate = label + String.join("; ", items.subList(0, count)) + ".";
            int cost = tokens(candidate);
            if (spent[0] + cost <= EXTRA_TOKENS) {
                spent[0] += cost;
                parts.add(candidate);
                return;
            }
        }
    }

    static int tokens(String text) {
        String stripped = text.strip();
        return stripped.isEmpty() ? 0 : (int) Math.ceil(stripped.split("\\s+").length * TOKENS_PER_WORD);
    }
}
