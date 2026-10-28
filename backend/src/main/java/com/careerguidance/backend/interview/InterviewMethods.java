package com.careerguidance.backend.interview;

import java.util.List;

/**
 * How an answer is looked at, beside the points it covers (Decision 74, kept by Decision 99). A format names its method: one of the
 * four the knowledge base teaches from careers-service sources (STAR, with CAR as its alternative; Present, Past, Future; strength,
 * evidence, value), or {@code steps}, when the format's own steps, which the catalogue cites, are the method.
 *
 * <p>Each named method carries a short example by a fictional candidate (v2 plan 6.11: "a short example answer by a fictional
 * candidate may illustrate a method, clearly labelled"; M-30 lifted the rule that left it out because a small model would copy it).
 * The examples are fixed text, set in fields far from most students' own and shown once a session, so they show the shape of an
 * answer without being one the student could hand back.
 */
public enum InterviewMethods {

    PRESENT_PAST_FUTURE("present-past-future", "Present, Past, Future", List.of("present", "past", "future"),
            "I'm in my final year of a diploma in catering, and I run the weekend stall at our church fundraiser [present]. "
                    + "Before that I worked two school holidays in my aunt's restaurant kitchen, which is where I learned to keep "
                    + "to food-safety rules under pressure [past]. I want to train as a kitchen supervisor, because I enjoy "
                    + "organising a busy service more than cooking alone [future]."),
    STAR("star", "STAR", List.of("situation", "task", "action", "result"),
            "In my second year our drama club's lights failed an hour before a show [situation]. I was the stage manager, so "
                    + "getting the show on was my job [task]. I borrowed two lamps from the chapel, moved the actors downstage and "
                    + "changed the cues on the script [action]. The show started ten minutes late and the audience never knew "
                    + "anything had gone wrong [result]."),
    CAR("car", "CAR", List.of("context", "action", "result"),
            "Our football team's kit fund was short before the county league [context]. I organised a car wash with three "
                    + "teammates and kept the record of what came in [action]. We covered the shortfall in two weekends [result]."),
    STRENGTH_EVIDENCE_VALUE("strength-evidence-value", "strength, evidence, value", List.of("strength", "evidence", "value"),
            "I'm patient with people who are learning [strength]. For a year I taught my grandmother to use mobile money, one "
                    + "step a week, until she could send money on her own [evidence]. In a library assistant's job that patience "
                    + "would help readers who are new to the catalogue [value]."),
    /** The format's own steps, from the catalogue; no fixed example. */
    STEPS("steps", "the steps for this kind of question", List.of(), null);

    private final String key;
    private final String label;
    private final List<String> parts;
    private final String example;

    InterviewMethods(String key, String label, List<String> parts, String example) {
        this.key = key;
        this.label = label;
        this.parts = parts;
        this.example = example;
    }

    /** The catalogue's name for the method. */
    public String key() {
        return key;
    }

    /** How the method is named to the student. */
    public String label() {
        return label;
    }

    /** The parts of a named method; empty for {@link #STEPS}. */
    public List<String> parts() {
        return parts;
    }

    /** The fixed example by a fictional candidate, or null. */
    public String example() {
        return example;
    }

    /** The method a format names; {@link #STEPS} for anything else. */
    public static InterviewMethods of(String key) {
        for (InterviewMethods m : values()) {
            if (m.key.equals(key)) {
                return m;
            }
        }
        return STEPS;
    }

    /** The method's parts, or a format's own steps when the method is {@link #STEPS}. */
    public List<String> partsFor(InterviewFormats.Format format) {
        return this == STEPS && format != null ? format.steps() : parts;
    }
}
