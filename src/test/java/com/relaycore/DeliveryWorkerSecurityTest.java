package com.relaycore;

import com.sun.net.httpserver.HttpServer;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@SpringBootTest(properties = {
        "relay.api-key=integration-test-key",
        "relay.allow-private-urls=true",
        "relay.workers=1"
})
class DeliveryWorkerSecurityTest {

    @Autowired
    private DeliveryWorker worker;

    @Autowired
    private ReceiverUrlValidator receiverUrlValidator;

    @Test
    void httpClientUsesValidatedDnsResolver() throws Exception {
        List<InetAddress> validatedAddresses =
                receiverUrlValidator.resolveAndValidate("localhost");

        List<InetAddress> clientAddresses =
                worker.httpClientForTesting()
                        .dns()
                        .lookup("localhost");

        assertFalse(validatedAddresses.isEmpty());
        assertEquals(validatedAddresses, clientAddresses);
    }

    @Test
    void httpClientDoesNotFollowRedirects() throws Exception {
        AtomicInteger destinationHits = new AtomicInteger();

        HttpServer destinationServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0
        );

        HttpServer redirectServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0
        );

        destinationServer.createContext("/target", exchange -> {
            destinationHits.incrementAndGet();

            byte[] body = "reached".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        String destinationUrl =
                "http://127.0.0.1:"
                        + destinationServer.getAddress().getPort()
                        + "/target";

        redirectServer.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", destinationUrl);
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        destinationServer.start();
        redirectServer.start();

        try {
            String redirectUrl =
                    "http://127.0.0.1:"
                            + redirectServer.getAddress().getPort()
                            + "/redirect";

            Request request = new Request.Builder()
                    .url(redirectUrl)
                    .post(RequestBody.create(
                            "{}",
                            MediaType.get("application/json")
                    ))
                    .build();

            try (Response response =
                         worker.httpClientForTesting()
                                 .newCall(request)
                                 .execute()) {

                assertEquals(302, response.code());
                assertEquals(0, destinationHits.get());
            }
        } finally {
            redirectServer.stop(0);
            destinationServer.stop(0);
        }
    }
}