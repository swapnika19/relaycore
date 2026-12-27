
package com.relaycore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RulesTest {

    @Test
    void shouldGenerateCorrectHmacSignature() {
        String secret = "key";
        String data = "The quick brown fox jumps over the lazy dog";

        String signature = Rules.sign(secret, data);

        assertEquals(
                "f7bc83f430538424b13298e6aa6fb143"
                        + "ef4d59a14946175997479dbc2d1a3cd8",
                signature
        );
    }

    @Test
    void shouldRecognizeRetryableStatusCodes() {
        assertTrue(Rules.retryable(0));
        assertTrue(Rules.retryable(408));
        assertTrue(Rules.retryable(429));
        assertTrue(Rules.retryable(500));
        assertTrue(Rules.retryable(503));

        assertFalse(Rules.retryable(200));
        assertFalse(Rules.retryable(400));
        assertFalse(Rules.retryable(401));
        assertFalse(Rules.retryable(404));
    }

    @Test
    void shouldRespectMaximumAttempts() {
        assertEquals(5, Rules.MAX_ATTEMPTS);
    }

    @Test
    void shouldGenerateExponentialBackoffWithJitter() {
        long first = Rules.delaySeconds(1);
        long second = Rules.delaySeconds(2);
        long third = Rules.delaySeconds(3);
        long fourth = Rules.delaySeconds(4);
        long fifth = Rules.delaySeconds(5);

        assertTrue(first >= 10 && first < 15);
        assertTrue(second >= 20 && second < 30);
        assertTrue(third >= 40 && third < 60);
        assertTrue(fourth >= 80 && fourth < 120);
        assertTrue(fifth >= 160 && fifth < 240);
    }
}
