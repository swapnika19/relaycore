
package com.relaycore;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(properties = {
        "relay.api-key=integration-test-key",
        "relay.allow-private-urls=true",
        "relay.workers=1"
})
class WorkerRecoveryTest {

    @Autowired
    private JdbcClient jdbc;

    private HttpServer server;
    private ExecutorService executor;
    private String receiverUrl;

    @BeforeEach
    void startReceiver() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/receive", exchange -> {
            byte[] response = "OK".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });

        executor = Executors.newFixedThreadPool(2);
        server.setExecutor(executor);
        server.start();

        receiverUrl = "http://127.0.0.1:"
                + server.getAddress().getPort() + "/receive";
    }

    @AfterEach
    void stopReceiver() {
        if (server != null) {
            server.stop(0);
        }

        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Test
    void expiredLeaseIsRecoveredByAnotherWorker() throws Exception {

        String eventType = "RECOVERY_TEST_" + UUID.randomUUID();
        String secret = "recovery-test-secret";

        Long receiverId = jdbc.sql("""
                INSERT INTO receiver (url, secret, event_type, active)
                VALUES (:url, :secret, :eventType, true)
                RETURNING id
                """)
                .param("url", receiverUrl)
                .param("secret", secret)
                .param("eventType", eventType)
                .query(Long.class)
                .single();

        Long eventId = jdbc.sql("""
                INSERT INTO event (type, payload, idempotency_key)
                VALUES (:type, :payload, :key)
                RETURNING id
                """)
                .param("type", eventType)
                .param("payload", "{\"test\":\"recovery\"}")
                .param("key", UUID.randomUUID().toString())
                .query(Long.class)
                .single();

        String oldToken = UUID.randomUUID().toString();

        Long deliveryId = jdbc.sql("""
                INSERT INTO delivery (
                    event_id,
                    receiver_id,
                    status,
                    attempt_count,
                    next_attempt_at,
                    lease_until,
                    lease_token
                )
                VALUES (
                    ?,
                    ?,
                    'IN_PROGRESS',
                    1,
                    now(),
                    now() - interval '5 seconds',
                    ?
                )
                RETURNING id
                """)
                .params(eventId, receiverId, UUID.fromString(oldToken))
                .query(Long.class)
                .single();

        assertNotNull(deliveryId);

        long deadline = System.currentTimeMillis() + 15000;
        String status = "IN_PROGRESS";

        while (System.currentTimeMillis() < deadline) {
            status = jdbc.sql("""
                    SELECT status
                    FROM delivery
                    WHERE id = ?
                    """)
                    .param(deliveryId)
                    .query(String.class)
                    .single();

            if ("SUCCEEDED".equals(status) || "DEAD".equals(status)) {
                break;
            }

            Thread.sleep(250);
        }

        assertEquals("SUCCEEDED", status);

        Integer attempts = jdbc.sql("""
                SELECT attempt_count
                FROM delivery
                WHERE id = ?
                """)
                .param(deliveryId)
                .query(Integer.class)
                .single();

        Integer attemptRecords = jdbc.sql("""
                SELECT COUNT(*)
                FROM delivery_attempt
                WHERE delivery_id = ?
                """)
                .param(deliveryId)
                .query(Integer.class)
                .single();

        assertEquals(2, attempts);
        assertEquals(1, attemptRecords);
    }
}
