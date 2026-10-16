package com.careerguidance.backend.assistant;

import com.careerguidance.backend.conversation.Grounding;

/**
 * What a flow answers with: the text to show and the record of what it was built from. A not-covered reply carries an
 * empty grounding record, as it always has.
 */
public record Reply(String text, Grounding grounding) {
}
