package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** E3's tree (e3-conversation-branches-plan.md §4), on a tree built by hand: the path, the versions and the branch as it was left. */
class ConversationTreeTest {

    /**
     * 1 (question) - 2 (answer) - 3 (question) - 4 (answer); 3 edited as 5 - 6; 6 regenerated as 7; the first question edited as 8 - 9.
     */
    private static final ConversationTree TREE = ConversationTree.of(List.of(
            new ConversationTree.Node(1, null), new ConversationTree.Node(2, 1L), new ConversationTree.Node(3, 2L),
            new ConversationTree.Node(4, 3L), new ConversationTree.Node(5, 2L), new ConversationTree.Node(6, 5L),
            new ConversationTree.Node(7, 5L), new ConversationTree.Node(8, null), new ConversationTree.Node(9, 8L)));

    @Test
    void thePathIsTheHeadAndItsAncestorsRootFirst() {
        assertThat(TREE.path(4L)).containsExactly(1L, 2L, 3L, 4L);
        assertThat(TREE.path(7L)).containsExactly(1L, 2L, 5L, 7L);
        assertThat(TREE.path(9L)).containsExactly(8L, 9L);
        assertThat(TREE.path(null)).isEmpty();
        assertThat(TREE.path(99L)).isEmpty();
    }

    @Test
    void versionsShareAParentAndAreCountedInTheOrderTheyWereWritten() {
        assertThat(TREE.versions(5)).isEqualTo(new ConversationTree.Versions(2, 2, 3L, null));
        assertThat(TREE.versions(6)).isEqualTo(new ConversationTree.Versions(1, 2, null, 7L));
        assertThat(TREE.versions(8)).as("the first message's versions are the roots").isEqualTo(new ConversationTree.Versions(2, 2, 1L, null));
        assertThat(TREE.versions(4)).isEqualTo(new ConversationTree.Versions(1, 1, null, null));
    }

    @Test
    void switchingToAVersionShowsItsBranchAsTheStudentLeftIt() {
        assertThat(TREE.newestLeafUnder(3)).isEqualTo(4L);
        assertThat(TREE.newestLeafUnder(5)).as("the newest answer under the edited question").isEqualTo(7L);
        assertThat(TREE.newestLeafUnder(1)).as("the newest branch under the first question").isEqualTo(7L);
        assertThat(TREE.newestLeafUnder(9)).isEqualTo(9L);
    }
}
