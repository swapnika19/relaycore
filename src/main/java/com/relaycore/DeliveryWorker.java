
package com.relaycore;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import okhttp3.Dns;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.net.Proxy;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class DeliveryWorker {

    private static final Logger log =
            LoggerFactory.getLogger(DeliveryWorker.class);

    private static final MediaType JSON =
            MediaType.get("application/json; charset=utf-8");

    private final JdbcClient db;
    private final int workers;
    private final TransactionTemplate tx;
    private final ReceiverUrlValidator receiverUrlValidator;
    private final OkHttpClient http;

    private ScheduledExecutorService pool;

    record Claim(long id, int attempt, long attemptId, UUID token) {}

    DeliveryWorker(
            JdbcClient db,
            @Value("${relay.workers}") int workers,
            PlatformTransactionManager transactionManager,
            ReceiverUrlValidator receiverUrlValidator) {

        this.db = db;
        this.workers = workers;
        this.tx = new TransactionTemplate(transactionManager);
        this.receiverUrlValidator = receiverUrlValidator;

        // Validate DNS results before OkHttp connects.
        Dns pinnedDns = hostname ->
                this.receiverUrlValidator.resolveAndValidate(hostname);

        this.http = new OkHttpClient.Builder()
                .dns(pinnedDns)
                .connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(10))
                .writeTimeout(Duration.ofSeconds(10))
                .callTimeout(Duration.ofSeconds(10))
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .proxy(Proxy.NO_PROXY)
                .build();
    }

    @PostConstruct
    void start() {

        pool = Executors.newScheduledThreadPool(workers);

        for (int i = 0; i < workers; i++) {
            pool.scheduleWithFixedDelay(
                    this::runOnce,
                    2,
                    1,
                    TimeUnit.SECONDS
            );
        }
    }

    @PreDestroy
    void stop() {

        if (pool == null) {
            return;
        }

        pool.shutdown();

        try {
            if (!pool.awaitTermination(15, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void runOnce() {

        try {
            UUID token = UUID.randomUUID();

            Claim claim = tx.execute(transaction -> {

                var rows = db.sql("""
                        UPDATE delivery
                        SET status = 'IN_PROGRESS',
                            attempt_count = attempt_count + 1,
                            lease_until = now() + interval '60 seconds',
                            lease_token = ?
                        WHERE id = (
                            SELECT id
                            FROM delivery
                            WHERE (status = 'PENDING'
                                   AND next_attempt_at <= now())
                               OR (status = 'IN_PROGRESS'
                                   AND lease_until < now())
                            ORDER BY next_attempt_at
                            FOR UPDATE SKIP LOCKED
                            LIMIT 1
                        )
                        RETURNING id, attempt_count
                        """)
                        .param(token)
                        .query()
                        .listOfRows();

                if (rows.isEmpty()) {
                    return null;
                }

                Map<String, Object> row = rows.get(0);

                long id = ((Number) row.get("id")).longValue();

                int attempt =
                        ((Number) row.get("attempt_count")).intValue();

                long attemptId = db.sql("""
                        INSERT INTO delivery_attempt
                            (delivery_id, response_code, error, duration_ms)
                        VALUES (?, NULL, NULL, NULL)
                        RETURNING id
                        """)
                        .param(id)
                        .query(Long.class)
                        .single();

                return new Claim(id, attempt, attemptId, token);
            });

            if (claim != null) {
                send(claim);
            }

        } catch (Exception e) {
            log.error("Worker failed", e);
        }
    }

    private void send(Claim claim) {

        long id = claim.id();
        UUID token = claim.token();
        long attemptId = claim.attemptId();

        Map<String, Object> job;

        try {
            job = db.sql("""
                    SELECT d.attempt_count,
                           r.url,
                           r.secret,
                           e.id AS event_id,
                           e.payload
                    FROM delivery d
                    JOIN receiver r ON r.id = d.receiver_id
                    JOIN event e ON e.id = d.event_id
                    WHERE d.id = ?
                      AND d.lease_token = ?
                    """)
                    .params(id, token)
                    .query()
                    .singleRow();

        } catch (Exception e) {
            log.error("Could not load delivery {}", id, e);

            db.sql("""
                    UPDATE delivery_attempt
                    SET error = ?, duration_ms = 0
                    WHERE id = ?
                    """)
                    .params("Could not load delivery: " + e, attemptId)
                    .update();

            return;
        }

        String payload = (String) job.get("payload");
        String url = (String) job.get("url");

        String time = String.valueOf(
                System.currentTimeMillis() / 1000
        );

        long start = System.currentTimeMillis();

        int code = 0;
        String error = null;

        try {
            RequestBody body = RequestBody.create(payload, JSON);

            Request request = new Request.Builder()
                    .url(url)
                    .header("Content-Type", "application/json")
                    .header(
                            "X-Event-Id",
                            job.get("event_id").toString()
                    )
                    .header("X-Timestamp", time)
                    .header(
                            "X-Signature",
                            Rules.sign(
                                    (String) job.get("secret"),
                                    time + "." + payload
                            )
                    )
                    .post(body)
                    .build();

            try (Response response =
                         http.newCall(request).execute()) {
                code = response.code();
            }

        } catch (Exception e) {
            error = e.toString();
            log.warn("Delivery {} failed: {}", id, error);
        }

        long duration = System.currentTimeMillis() - start;

        int attempt = claim.attempt();

        boolean ok = code >= 200 && code < 300;

        boolean retry = !ok
                && Rules.retryable(code)
                && attempt < Rules.MAX_ATTEMPTS;

        String status = ok
                ? "SUCCEEDED"
                : retry ? "PENDING" : "DEAD";

        final int responseCode = code;
        final String responseError = error;
        final long elapsed = duration;
        final String finalStatus = status;

        final double delay = retry
                ? Rules.delaySeconds(attempt)
                : 0;

        try {
            tx.executeWithoutResult(transaction -> {

                int updated = db.sql("""
                        UPDATE delivery
                        SET status = ?,
                            next_attempt_at =
                                now() + make_interval(secs => ?),
                            lease_until = NULL,
                            lease_token = NULL
                        WHERE id = ?
                          AND lease_token = ?
                        """)
                        .params(
                                finalStatus,
                                delay,
                                id,
                                token
                        )
                        .update();

                if (updated == 0) {
                    return;
                }

                db.sql("""
                        UPDATE delivery_attempt
                        SET response_code = ?,
                            error = ?,
                            duration_ms = ?
                        WHERE id = ?
                        """)
                        .params(
                                responseCode,
                                responseError,
                                elapsed,
                                attemptId
                        )
                        .update();
            });

        } catch (Exception e) {
            log.error(
                    "Could not update delivery result for {}",
                    id,
                    e
            );
        }
    }
    OkHttpClient httpClientForTesting() {
        return http;
    }
}
