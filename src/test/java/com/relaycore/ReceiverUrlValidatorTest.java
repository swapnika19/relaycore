
package com.relaycore;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ReceiverUrlValidatorTest {

    private InetAddress ip(String address) throws UnknownHostException {
        return InetAddress.getByName(address);
    }

    @Test
    void shouldRejectLocalhostWhenPrivateUrlsAreDisabled() {

        ReceiverUrlValidator validator =
                new ReceiverUrlValidator(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate("http://127.0.0.1:9000/receive")
        );
    }

    @Test
    void shouldAllowLocalhostWhenPrivateUrlsAreEnabled()
            throws Exception {

        ReceiverUrlValidator validator =
                new ReceiverUrlValidator(true);

        List<InetAddress> addresses =
                validator.resolveAndValidate("127.0.0.1");

        assertFalse(addresses.isEmpty());
        assertTrue(addresses.get(0).isLoopbackAddress());
    }

    @Test
    void shouldRejectMetadataHostname() {

        ReceiverUrlValidator validator =
                new ReceiverUrlValidator(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        "http://metadata.google.internal/"
                )
        );
    }

    @Test
    void shouldRejectMixedPublicAndPrivateDnsAnswers()
            throws Exception {

        ReceiverUrlValidator validator =
                new ReceiverUrlValidator(
                        false,
                        host -> new InetAddress[] {
                                ip("8.8.8.8"),
                                ip("127.0.0.1")
                        }
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.resolveAndValidate("example.test")
        );
    }

    @Test
    void shouldRejectPrivateAddressAfterDnsAnswerChanges()
            throws Exception {

        AtomicInteger calls = new AtomicInteger();

        ReceiverUrlValidator validator =
                new ReceiverUrlValidator(
                        false,
                        host -> {
                            if (calls.incrementAndGet() == 1) {
                                return new InetAddress[] {
                                        ip("8.8.8.8")
                                };
                            }

                            return new InetAddress[] {
                                    ip("127.0.0.1")
                            };
                        }
                );

        assertTrue(
                validator.resolveAndValidate("example.test")
                        .get(0).getHostAddress().equals("8.8.8.8")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.resolveAndValidate("example.test")
        );

        assertEquals(2, calls.get());
    }

    @Test
    void shouldRejectEmptyDnsAnswers() {

        ReceiverUrlValidator validator =
                new ReceiverUrlValidator(
                        false,
                        host -> new InetAddress[0]
                );

        assertThrows(
                UnknownHostException.class,
                () -> validator.resolveAndValidate("example.test")
        );
    }
}
