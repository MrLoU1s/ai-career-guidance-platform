package com.careerguidance.backend.conversation;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Long> {

    List<Message> findByConversationIdOrderByIdAsc(Long conversationId);

    /**
     * The tree of each given conversation, without the messages' text (E3): id, parent, conversation and sender, for the list's
     * titles, which come from each conversation's shown path.
     */
    @Query(value = "SELECT message_id, parent_message_id, conversation_id, sender FROM messages WHERE conversation_id IN (:conversationIds)",
            nativeQuery = true)
    List<Object[]> links(@Param("conversationIds") Collection<Long> conversationIds);

    /** The earliest message of the given sender in each of the given conversations (one row per conversation). */
    @Query("""
            select m from Message m
            where m.conversationId in :conversationIds and m.sender = :sender
              and m.id = (select min(f.id) from Message f
                          where f.conversationId = m.conversationId and f.sender = :sender)""")
    List<Message> firstBySender(@Param("conversationIds") Collection<Long> conversationIds,
            @Param("sender") Message.Sender sender);
}
