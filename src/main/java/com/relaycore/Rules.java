package com.relaycore;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Rules {
    static final int MAX_ATTEMPTS = 5;

    static String sign(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // code 0 means a network error or timeout
    static boolean retryable(int code) { return code == 0 || code == 408 || code == 429 || code >= 500; }

    // exponential backoff with jitter: about 10s, 20s, 40s, 80s
    static long delaySeconds(int attempt) {
        long base = 10L << (attempt - 1);
        return base + ThreadLocalRandom.current().nextLong(base / 2);
    }
}
