
package com.relaycore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(properties = {
        "relay.api-key=integration-test-key",
        "relay.allow-private-urls=true",
        "relay.workers=1"
})
@Transactional
class DatabaseIntegrityTest {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void eventDeliveryAndAttemptRelationshipsRemainConsistent() {

        String unique = UUID.randomUUID().toString();

        Long receiverId = jdbc.sql("""
                INSERT INTO receiver (url, secret, event_type, active)
                VALUES (
                    'http://localhost:9000/receive',
                    'integrity-test-secret',
                    :eventType,
                    true
                )
                RETURNING id
                """)
                .param("eventType", "INTEGRITY_" + unique)
                .query(Long.class)
                .single();

        Long eventId = jdbc.sql("""
                INSERT INTO event (type, payload, idempotency_key)
                VALUES (:type, :payload, :key)
                RETURNING id
                """)
                .param("type", "INTEGRITY_" + unique)
                .param("payload", "{\"test\":\"integrity\"}")
                .param("key", unique)
                .query(Long.class)
                .single();

        Long deliveryId = jdbc.sql("""
                INSERT INTO delivery (
                    event_id,
                    receiver_id,
                    status,
                    attempt_count,
                    next_attempt_at
                )
                VALUES (?, ?, 'SUCCEEDED', 1, now())
                RETURNING id
                """)
                .params(eventId, receiverId)
                .query(Long.class)
                .single();

        Long attemptId = jdbc.sql("""
                INSERT INTO delivery_attempt (
                    delivery_id,
                    response_code,
                    error,
                    duration_ms
                )
                VALUES (?, 200, NULL, 150)
                RETURNING id
                """)
                .param(deliveryId)
                .query(Long.class)
                .single();

        assertNotNull(receiverId);
        assertNotNull(eventId);
        assertNotNull(deliveryId);
        assertNotNull(attemptId);

        Integer relationshipCount = jdbc.sql("""
                SELECT COUNT(*)
                FROM delivery d
                JOIN event e ON e.id = d.event_id
                JOIN receiver r ON r.id = d.receiver_id
                JOIN delivery_attempt a ON a.delivery_id = d.id
                WHERE d.id = ?
                  AND e.id = ?
                  AND r.id = ?
                """)
                .params(deliveryId, eventId, receiverId)
                .query(Integer.class)
                .single();

        assertEquals(1, relationshipCount);

        Integer attemptCount = jdbc.sql("""
                SELECT COUNT(*)
                FROM delivery_attempt
                WHERE delivery_id = ?
                """)
                .param(deliveryId)
                .query(Integer.class)
                .single();

        assertEquals(1, attemptCount);
    }
}
