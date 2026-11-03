package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.careerguidance.backend.auth.PasswordRules.Rule;

/** Decision 100(a)'s rule, each part at its boundary (v2 plan §6.16's tests). */
class PasswordRulesTest {

    private static final String EMAIL = "jane.wanjiru@strathmore.edu";

    @Test
    void twelveCharactersWithAllFourTypesIsAcceptedAndElevenIsNot() {
        assertThat(PasswordRules.unmet("Kilifi#Mango7", EMAIL)).isEmpty();           // 13
        assertThat(PasswordRules.unmet("Kilifi#Mang7", EMAIL)).isEmpty();            // 12
        assertThat(PasswordRules.unmet("Kilifi#Man7", EMAIL)).containsExactly(Rule.LENGTH); // 11
    }

    @Test
    void sixtyFourCharactersIsTheMostAndSixtyFiveIsTooMany() {
        String sixtyFour = "Aa1!" + "x".repeat(60);
        assertThat(PasswordRules.unmet(sixtyFour, EMAIL)).isEmpty();
        assertThat(PasswordRules.unmet(sixtyFour + "x", EMAIL)).containsExactly(Rule.LENGTH);
    }

    @Test
    void eachCharacterTypeIsNeeded() {
        assertThat(PasswordRules.unmet("KILIFI#MANGO7", EMAIL)).containsExactly(Rule.LOWER);
        assertThat(PasswordRules.unmet("kilifi#mango7", EMAIL)).containsExactly(Rule.UPPER);
        assertThat(PasswordRules.unmet("Kilifi#Mangoes", EMAIL)).containsExactly(Rule.NUMBER);
        assertThat(PasswordRules.unmet("Kilifi7Mangoes", EMAIL)).containsExactly(Rule.SPECIAL);
    }

    @Test
    void spacesAreAllowedButAreNotTheSpecialCharacter() {
        assertThat(PasswordRules.unmet("Tea at Kilimani 4pm", EMAIL)).containsExactly(Rule.SPECIAL);
        assertThat(PasswordRules.unmet("Tea at Kilimani 4pm!", EMAIL)).isEmpty();
    }

    @Test
    void lettersBeyondEnglishCountAndTheByteLimitHolds() {
        assertThat(PasswordRules.unmet("Ünïcödé-wörd-9", EMAIL)).isEmpty();
        // 39 characters but 75 bytes: within the length, beyond what bcrypt reads.
        assertThat(PasswordRules.unmet("Aé1!" + "é".repeat(35), EMAIL)).containsExactly(Rule.BYTES);
    }

    @ParameterizedTest
    @ValueSource(strings = { "Password1!", "Password123!", "P@ssw0rd2026!", "!!Password!!1", "Qwerty123456!", "Iloveyou2026!",
            "$unshine2026!", "Strathmore2026!", "Nairobi#2026", "Admin12345!!" })
    void commonPasswordsAreRefusedHoweverTheyAreDressed(String common) {
        assertThat(PasswordRules.unmet(common, EMAIL)).contains(Rule.COMMON);
    }

    @ParameterizedTest
    @ValueSource(strings = { "Tea at Kilimani 4pm!", "Mango-Lorry-Sunrise-42", "Kilifi#Mango7", "Correct Horse 9 Battery!" })
    void ordinaryStrongPasswordsAreNotTakenForCommonOnes(String strong) {
        assertThat(PasswordRules.unmet(strong, EMAIL)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Jane.Wanjiru#2026", "XxWanjiruxX#99", "Wanj1ru-Kenya-7!" })
    void aPasswordContainingTheEmailAddressIsRefused(String withEmail) {
        assertThat(PasswordRules.unmet(withEmail, EMAIL)).contains(Rule.EMAIL);
    }

    @Test
    void theEmailRuleIsLeftOutWhenNoAddressIsKnown() {
        assertThat(PasswordRules.unmet("Jane.Wanjiru#2026", null)).isEmpty();
    }

    @Test
    void theMessageNamesWhatIsStillNeededInTheChecklistsWords() {
        assertThat(PasswordRules.message(PasswordRules.unmet("short", EMAIL)))
                .isEqualTo("Needs 12 to 64 characters, an upper-case letter, a number and a special character, such as ! or #.");
        assertThat(PasswordRules.message(EnumSet.of(Rule.NUMBER))).isEqualTo("Needs a number.");
        assertThat(PasswordRules.message(EnumSet.of(Rule.COMMON))).isEqualTo(PasswordRules.COMMON_MESSAGE);
        assertThat(PasswordRules.message(EnumSet.of(Rule.EMAIL))).isEqualTo(PasswordRules.EMAIL_MESSAGE);
        assertThat(PasswordRules.message(EnumSet.noneOf(Rule.class))).isNull();
    }

    @Test
    void theCoreStripsDigitsAndSymbolsAtTheEndsAndUndoesSwaps() {
        assertThat(PasswordRules.cores("Password1!")).contains("password");
        assertThat(PasswordRules.cores("P@ssw0rd2026!")).contains("password");
        assertThat(PasswordRules.cores("$ecret123!")).contains("secret");
    }
}
