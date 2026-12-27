
package com.relaycore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "relay.api-key=integration-test-key",
        "relay.allow-private-urls=true",
        "relay.workers=1"
})
@AutoConfigureMockMvc
class ApiIntegrationTest {

    @Autowired
    MockMvc mvc;

    private static final String API_KEY = "integration-test-key";

    @Test
    void healthIsPublic() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void protectedEndpointRejectsMissingApiKey() throws Exception {
        mvc.perform(get("/deliveries"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void receiverCanBeRegistered() throws Exception {
        String body = """
                {
                  "url": "http://localhost:9000",
                  "secret": "integration-secret-123",
                  "eventType": "INTEGRATION_TEST"
                }
                """;

        mvc.perform(post("/receivers")
                        .header("X-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber());
    }

    @Test
    void duplicateEventsReturnSameEventId() throws Exception {
        String key = "integration-" + UUID.randomUUID();

        String payload = """
                {"orderId":"test-1001","amount":500}
                """;

        mvc.perform(post("/events")
                        .header("X-API-Key", API_KEY)
                        .header("X-Event-Type", "NO_MATCHING_RECEIVER")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));

        mvc.perform(post("/events")
                        .header("X-API-Key", API_KEY)
                        .header("X-Event-Type", "NO_MATCHING_RECEIVER")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));
    }
}
