package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    /** Only the owner's: another student's conversation is indistinguishable from one that does not exist. */
    Optional<Conversation> findByIdAndUserId(Long id, Long userId);

    List<Conversation> findByUserIdOrderByStartedAtDescIdDesc(Long userId);
}
