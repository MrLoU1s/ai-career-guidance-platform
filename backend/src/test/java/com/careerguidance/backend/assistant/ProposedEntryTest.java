package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * An entry the assistant offers for the profile is cut to the profile's cap at the last whole word, never inside one (Sprint 4A's
 * real-model pass offered "Fault-finding and troubleshoot" for "Fault-finding and troubleshooting"), and keeps what fits as it is.
 */
class ProposedEntryTest {

    @Test
    void anEntryOverTheCapIsCutAtTheLastWholeWordAndOneThatFitsIsKept() {
        assertThat(AssistantToolbox.clean("Fault-finding and troubleshooting", 30)).isEqualTo("Fault-finding and");
        assertThat(AssistantToolbox.clean("Laptop and hardware repair", 30)).isEqualTo("Laptop and hardware repair");
        assertThat(AssistantToolbox.clean("Supercalifragilisticexpialidocious-ness", 30)).hasSize(30);
        assertThat(AssistantToolbox.clean("Networks, security, and cloud", 20)).isEqualTo("Networks, security");
    }
}
