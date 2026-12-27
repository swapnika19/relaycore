
package com.relaycore;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ApiController {

    record NewReceiver(String url, String secret, String eventType) {}

    private final JdbcClient db;
    private final ReceiverUrlValidator receiverUrlValidator;

    ApiController(
            JdbcClient db,
            ReceiverUrlValidator receiverUrlValidator) {
        this.db = db;
        this.receiverUrlValidator = receiverUrlValidator;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "UP");
    }

    @GetMapping("/receivers")
    List<Map<String, Object>> listReceivers() {
        return db.sql("""
                SELECT id, url, event_type, active
                FROM receiver
                ORDER BY id DESC
                """)
                .query()
                .listOfRows();
    }

    @PostMapping("/receivers")
    Map<String, Long> register(@RequestBody NewReceiver r) {

        if (r == null) {
            throw bad("Receiver details are required");
        }

        try {
            receiverUrlValidator.validate(r.url());
        } catch (IllegalArgumentException e) {
            throw bad(e.getMessage());
        }

        if (r.secret() == null || r.secret().length() < 16
                || r.eventType() == null || r.eventType().isBlank()) {
            throw bad("eventType and a secret of 16+ characters are required");
        }

        long id = db.sql("""
                INSERT INTO receiver (url, secret, event_type)
                VALUES (?, ?, ?)
                RETURNING id
                """)
                .params(r.url(), r.secret(), r.eventType())
                .query(Long.class)
                .single();

        return Map.of("id", id);
    }

    @GetMapping("/events")
    List<Map<String, Object>> listEvents() {
        return db.sql("""
                SELECT id, type, payload, idempotency_key
                FROM event
                ORDER BY id DESC
                LIMIT 100
                """)
                .query()
                .listOfRows();
    }

    @PostMapping("/events")
    @Transactional
    Map<String, Object> ingest(
            @RequestHeader("X-Event-Type") String type,
            @RequestHeader("Idempotency-Key") String idemKey,
            @RequestBody String payload) {

        Optional<Long> created = db.sql("""
                INSERT INTO event (type, payload, idempotency_key)
                VALUES (?, ?, ?)
                ON CONFLICT (idempotency_key)
                DO NOTHING
                RETURNING id
                """)
                .params(type, payload, idemKey)
                .query(Long.class)
                .optional();

        if (created.isEmpty()) {
            long existing = db.sql("""
                    SELECT id
                    FROM event
                    WHERE idempotency_key = ?
                    """)
                    .param(idemKey)
                    .query(Long.class)
                    .single();

            return Map.of(
                    "eventId", existing,
                    "duplicate", true
            );
        }

        db.sql("""
                INSERT INTO delivery (event_id, receiver_id)
                SELECT ?, id
                FROM receiver
                WHERE active AND event_type = ?
                """)
                .params(created.get(), type)
                .update();

        return Map.of(
                "eventId", created.get(),
                "duplicate", false
        );
    }

    @GetMapping("/deliveries")
    List<Map<String, Object>> history() {

        return db.sql("""
                SELECT id, event_id, receiver_id,
                       status, attempt_count
                FROM delivery
                ORDER BY id DESC
                LIMIT 100
                """)
                .query()
                .listOfRows();
    }

    // Get one delivery with its event, receiver and attempt history.
    @GetMapping("/deliveries/{id}/details")
    Map<String, Object> deliveryDetails(@PathVariable long id) {

        List<Map<String, Object>> deliveryRows = db.sql("""
                SELECT
                    d.id,
                    d.event_id,
                    d.receiver_id,
                    d.status,
                    d.attempt_count,
                    d.next_attempt_at,
                    e.type AS event_type,
                    e.payload AS event_payload,
                    e.idempotency_key,
                    r.url AS receiver_url,
                    r.event_type AS receiver_event_type,
                    r.active AS receiver_active
                FROM delivery d
                JOIN event e ON e.id = d.event_id
                JOIN receiver r ON r.id = d.receiver_id
                WHERE d.id = ?
                """)
                .param(id)
                .query()
                .listOfRows();

        if (deliveryRows.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Delivery not found: " + id
            );
        }

        List<Map<String, Object>> attempts = db.sql("""
                SELECT
                    id,
                    delivery_id,
                    response_code,
                    error,
                    duration_ms,
                    created_at
                FROM delivery_attempt
                WHERE delivery_id = ?
                ORDER BY id ASC
                """)
                .param(id)
                .query()
                .listOfRows();

        return Map.of(
                "delivery", deliveryRows.get(0),
                "attempts", attempts
        );
    }

    @PostMapping("/deliveries/{id}/replay")
    void replay(@PathVariable long id) {

        int n = db.sql("""
                UPDATE delivery
                SET status = 'PENDING',
                    attempt_count = 0,
                    next_attempt_at = now(),
                    lease_until = NULL,
                    lease_token = NULL
                WHERE id = ?
                  AND status = 'DEAD'
                """)
                .param(id)
                .update();

        if (n == 0) {
            throw bad("Only DEAD deliveries can be replayed");
        }
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                msg
        );
    }
}
