
package com.relaycore;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "relay.api-key=integration-test-key",
        "relay.allow-private-urls=true",
        "relay.workers=2"
})
@AutoConfigureMockMvc
class WorkerConcurrencyTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient db;

    private HttpServer server;
    private ExecutorService receiverPool;

    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger maxConcurrent = new AtomicInteger();

    private CountDownLatch completed;

    private static final String API_KEY = "integration-test-key";

    @BeforeEach
    void startReceiver() throws Exception {
        completed = new CountDownLatch(6);

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);

        receiverPool = Executors.newFixedThreadPool(8);
        server.setExecutor(receiverPool);

        server.createContext("/receive", exchange -> {
            int current = active.incrementAndGet();

            maxConcurrent.accumulateAndGet(current, Math::max);
            requests.incrementAndGet();

            try {
                Thread.sleep(700);
                exchange.sendResponseHeaders(200, -1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                active.decrementAndGet();
                exchange.close();
                completed.countDown();
            }
        });

        server.start();
    }

    @AfterEach
    void stopReceiver() {
        if (server != null) {
            server.stop(0);
        }

        if (receiverPool != null) {
            receiverPool.shutdownNow();
        }
    }

    @Test
    void multipleWorkersProcessDeliveriesConcurrently() throws Exception {

        String receiverUrl = "http://127.0.0.1:"
                + server.getAddress().getPort() + "/receive";

        // Register six receivers.
        String eventType = "CONCURRENCY_TEST_" + UUID.randomUUID();

        for (int i = 0; i < 6; i++) {

            String body = """
                    {
                      "url": "%s",
                      "secret": "concurrency-secret-%d",
                      "eventType": "%s"
                    }
                    """.formatted(receiverUrl, i, eventType);

            mvc.perform(post("/receivers")
                            .header("X-API-Key", API_KEY)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }

        // Create one event that matches all six receivers.
        String key = "concurrency-" + UUID.randomUUID();

        mvc.perform(post("/events")
                        .header("X-API-Key", API_KEY)
                        .header("X-Event-Type", eventType)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"test":"concurrent-delivery"}
                                """))
                .andExpect(status().isOk());

        // Wait for all six receiver requests.
        assertTrue(
                completed.await(25, TimeUnit.SECONDS),
                "Not all six deliveries completed"
        );

        // Wait until all six delivery results are saved in PostgreSQL.
        long deadline = System.currentTimeMillis() + 10000;

        while (System.currentTimeMillis() < deadline) {

            Integer succeededCount = db.sql("""
                    SELECT COUNT(*)
                    FROM delivery d
                    JOIN event e ON e.id = d.event_id
                    WHERE e.idempotency_key = ?
                      AND d.status = 'SUCCEEDED'
                    """)
                    .param(key)
                    .query(Integer.class)
                    .single();

            if (succeededCount == 6) {
                break;
            }

            Thread.sleep(100);
        }

        // Verify delivery records.
        Integer total = db.sql("""
                SELECT COUNT(*)
                FROM delivery d
                JOIN event e ON e.id = d.event_id
                WHERE e.idempotency_key = ?
                """)
                .param(key)
                .query(Integer.class)
                .single();

        Integer succeeded = db.sql("""
                SELECT COUNT(*)
                FROM delivery d
                JOIN event e ON e.id = d.event_id
                WHERE e.idempotency_key = ?
                  AND d.status = 'SUCCEEDED'
                """)
                .param(key)
                .query(Integer.class)
                .single();

        Integer attempts = db.sql("""
                SELECT COUNT(*)
                FROM delivery_attempt a
                JOIN delivery d ON d.id = a.delivery_id
                JOIN event e ON e.id = d.event_id
                WHERE e.idempotency_key = ?
                """)
                .param(key)
                .query(Integer.class)
                .single();

        assertEquals(6, total);
        assertEquals(6, succeeded);
        assertEquals(6, requests.get());
        assertEquals(6, attempts);

        assertTrue(
                maxConcurrent.get() >= 2,
                "Workers did not process requests concurrently"
        );
    }
}
