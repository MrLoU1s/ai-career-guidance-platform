package com.careerguidance.backend.interest;

/**
 * The six kinds of work interest of Holland's scheme, in the order O*NET lists them (Realistic, Investigative, Artistic, Social,
 * Enterprising, Conventional). Each has the words a student reads for it, Decision 83(g)(3) word for word, checked against O*NET
 * 31.0's descriptions of the six types before the build and found to agree in substance.
 */
public enum InterestType {

    REALISTIC('R', "hands-on work with tools, machines, plants or animals (Realistic)"),
    INVESTIGATIVE('I', "investigating: studying and working out answers to problems (Investigative)"),
    ARTISTIC('A', "creating: designing and expressing ideas (Artistic)"),
    SOCIAL('S', "helping: teaching, advising and caring for people (Social)"),
    ENTERPRISING('E', "leading and persuading: starting, managing and selling (Enterprising)"),
    CONVENTIONAL('C', "organising information, records and procedures (Conventional)");

    private final char code;
    private final String label;

    InterestType(char code, String label) {
        this.code = code;
        this.label = label;
    }

    /** The letter the datasets use: R, I, A, S, E or C. */
    public char code() {
        return code;
    }

    /** The words a student reads for the type. */
    public String label() {
        return label;
    }

    /** The type with this letter; {@link IllegalArgumentException} for any other. */
    public static InterestType ofCode(char code) {
        for (InterestType type : values()) {
            if (type.code == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("not one of the six interest types: " + code);
    }

    /** The type with this letter, or null for none (an empty high-point code in the datasets). */
    public static InterestType ofCodeOrNull(String code) {
        return code == null || code.isBlank() ? null : ofCode(code.strip().charAt(0));
    }
}
