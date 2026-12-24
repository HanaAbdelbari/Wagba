package com.wagba.orders.messaging;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, ProcessedMessageId> {

    /** Returns 1 when this (consumer, event) pair is new, 0 when it was already processed. */
    @Modifying
    @Query(value = """
            INSERT INTO processed_messages (consumer_name, event_id)
            VALUES (:consumer, :eventId)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("consumer") String consumer, @Param("eventId") UUID eventId);
}