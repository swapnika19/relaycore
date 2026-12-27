# RelayCore
Needs JDK 21, Maven, PostgreSQL 18, Python 3.

1. `createdb -U postgres relaycore` (or create it in pgAdmin)
2. Set env vars DB_PASSWORD, API_KEY and ALLOW_PRIVATE_URLS=true (local only). In IntelliJ: Run > Edit Configurations.
3. `mvn test`, then `mvn spring-boot:run`
4. `python fake_receiver.py 200`
5. Send with header `X-API-Key: <API_KEY>`:
   - POST /receivers  `{"url":"http://localhost:9000","secret":"local-test-secret-123","eventType":"order.created"}` (Content-Type: application/json)
   - POST /events  any JSON body, headers `X-Event-Type: order.created`, `Idempotency-Key: 1`
   - GET /deliveries

Not built yet: per-receiver rate limits, integration and crash tests, load test, Dockerfile, deployment.
