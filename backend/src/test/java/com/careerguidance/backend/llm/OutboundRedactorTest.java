package com.careerguidance.backend.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Decision 90, v2 plan 6.3 (item 1.7): nothing that leaves the server for the hosted model carries an email address, a phone number
 * or an identity number, and the masking leaves the numbers a student's questions are about (fees, years, points) alone.
 */
class OutboundRedactorTest {

    @Test
    void anEmailAddressIsReplacedWhereverItStands() {
        assertThat(OutboundRedactor.redact("Write to jane.wanjiru+cv@strathmore.edu or j_k@mail.co.ke today."))
                .isEqualTo("Write to [email removed] or [email removed] today.");
    }

    @ParameterizedTest
    @ValueSource(strings = { "0712345678", "0712 345 678", "0712-345-678", "0112345678", "+254712345678", "+254 712 345 678",
            "254712345678", "+44 20 7946 0958", "+1 (555) 123-4567", "00442079460958" })
    void aPhoneNumberInAnyOfTheFormsAKenyanStudentWritesIsReplaced(String number) {
        assertThat(OutboundRedactor.redact("Call me on " + number + " after five.")).isEqualTo("Call me on [phone removed] after five.");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ID number 12345678", "National ID: 23456789", "my id no. 3456789", "passport A1234567",
            "Passport No AK1234567" })
    void anIdentityNumberAfterTheWordsThatIntroduceOneIsReplaced(String text) {
        assertThat(OutboundRedactor.redact(text)).contains("[ID number removed]").doesNotContainPattern("\\d{6}");
    }

    @Test
    void eightDigitsWrittenTogetherAPassportShapeAndAnIndexNumberAreReplacedWithoutAnyIntroducingWord() {
        assertThat(OutboundRedactor.redact("It is 12345678.")).isEqualTo("It is [ID number removed].");
        assertThat(OutboundRedactor.redact("Travel document A1234567 expires soon")).isEqualTo("Travel document [ID number removed] expires soon");
        assertThat(OutboundRedactor.redact("KCSE index 12345678101/2020")).isEqualTo("KCSE index [ID number removed]");
    }

    @Test
    void theNumbersAQuestionIsAboutAreLeftAlone() {
        String text = "The fee is KSh 150,000 a year, from 2022-2025, with 46 points at KCSE 2023; C014 needs a B+ [1], v0.21.0, "
                + "applications open 12/03/2024, and a salary of 1500000 is a lot.";

        assertThat(OutboundRedactor.redact(text)).isEqualTo(text);
    }

    @Test
    void nullAndEmptyStayAsTheyAre() {
        assertThat(OutboundRedactor.redact(null)).isNull();
        assertThat(OutboundRedactor.redact("")).isEmpty();
    }

    @Test
    void aCvLosesItsContactDetailsAndItsProfileLinksInTheHeaderButKeepsTheProjectLinksBelow() {
        String cv = String.join("\n", "Jane Wanjiru", "jane@strathmore.edu | +254 712 345 678", "linkedin.com/in/jane-wanjiru",
                "https://github.com/jane", "", "PROFILE", "A statistics graduate.", "", "EDUCATION", "BSc Statistics, 2025", "", "SKILLS",
                "Excel, R, SQL", "", "PROJECTS", "Built a dashboard (https://github.com/jane/kra-dashboard).");

        String sent = OutboundRedactor.redactCv(cv);

        assertThat(sent).doesNotContain("jane@").doesNotContain("712").doesNotContain("linkedin.com").doesNotContain("github.com/jane\n");
        assertThat(sent).contains("[email removed] | [phone removed]").contains("[link removed]");
        assertThat(sent).contains("Built a dashboard (https://github.com/jane/kra-dashboard).").contains("Jane Wanjiru");
    }

    @Test
    void everyTextPartOfAMessageIsMaskedAndAnImagePartIsLeftWhole() {
        Map<String, Object> image = Map.of("type", "image_url", "image_url", Map.of("url", "data:image/png;base64,AAAA"));
        Map<String, Object> message = Map.of("role", "user",
                "content", List.of(Map.of("type", "text", "text", "mail me at a@b.co"), image));

        Map<String, Object> masked = OutboundRedactor.redactMessage(message);

        assertThat(masked.get("role")).isEqualTo("user");
        assertThat((List<?>) masked.get("content")).hasSize(2);
        assertThat(((Map<?, ?>) ((List<?>) masked.get("content")).get(0)).get("text")).isEqualTo("mail me at [email removed]");
        assertThat(((List<?>) masked.get("content")).get(1)).isEqualTo(image);
        assertThat(OutboundRedactor.redactMessage(Map.of("role", "system", "content", "x@y.com")).get("content"))
                .isEqualTo("[email removed]");
    }

    /** Decision 92: an earlier round's tool calls go back to the provider with the conversation, so their arguments are masked too. */
    @Test
    void theArgumentsOfAToolCallSentBackAreMaskedAndAToolResultIsMaskedLikeAnyText() {
        Map<String, Object> call = Map.of("id", "c1", "type", "function",
                "function", Map.of("name", "search_web", "arguments", "{\"query\": \"jobs for 0712 345 678\"}"));
        Map<String, Object> assistant = new java.util.HashMap<>(Map.of("role", "assistant", "tool_calls", List.of(call)));
        assistant.put("content", null);

        Map<String, Object> masked = OutboundRedactor.redactMessage(assistant);

        assertThat(masked.get("tool_calls").toString()).contains("[phone removed]").doesNotContain("345 678").contains("search_web");
        assertThat(OutboundRedactor.redactMessage(Map.of("role", "tool", "tool_call_id", "c1", "content", "write to me@x.org"))
                .get("content")).isEqualTo("write to [email removed]");
    }
}
