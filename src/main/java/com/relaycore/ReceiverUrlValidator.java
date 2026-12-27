
package com.relaycore;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;

@Component
public class ReceiverUrlValidator {

    @FunctionalInterface
    interface AddressResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final boolean allowPrivate;
    private final AddressResolver addressResolver;

    @Autowired
    public ReceiverUrlValidator(
            @Value("${relay.allow-private-urls:false}") boolean allowPrivate) {
        this(allowPrivate, InetAddress::getAllByName);
    }

    ReceiverUrlValidator(
            boolean allowPrivate,
            AddressResolver addressResolver) {
        this.allowPrivate = allowPrivate;
        this.addressResolver = addressResolver;
    }

    public void validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Receiver URL cannot be empty");
        }

        URI uri;

        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid receiver URL", ex);
        }

        String scheme = uri.getScheme();

        if (scheme == null ||
                !(scheme.equalsIgnoreCase("http") ||
                        scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException(
                    "Only HTTP and HTTPS receiver URLs are allowed");
        }

        String host = uri.getHost();

        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException(
                    "Receiver URL must contain a valid hostname");
        }

        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException(
                    "Receiver URL must not contain user information");
        }

        if (uri.getPort() < -1 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("Invalid receiver URL port");
        }

        try {
            resolveAndValidate(host);
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException(
                    "Receiver hostname could not be resolved", ex);
        }
    }

    List<InetAddress> resolveAndValidate(String rawHost)
            throws UnknownHostException {

        if (rawHost == null || rawHost.isBlank()) {
            throw new IllegalArgumentException("Hostname cannot be empty");
        }

        String host = rawHost.toLowerCase(Locale.ROOT);

        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }

        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }

        if (host.equals("metadata.google.internal")
                || host.equals("metadata.google")
                || host.equals("instance-data")
                || host.equals("metadata")) {
            throw new IllegalArgumentException(
                    "Cloud metadata endpoints are not allowed");
        }

        InetAddress[] addresses = addressResolver.resolve(host);

        if (addresses == null || addresses.length == 0) {
            throw new UnknownHostException(
                    "No IP addresses found for hostname: " + host);
        }

        for (InetAddress address : addresses) {
            if (address == null) {
                throw new IllegalArgumentException(
                        "DNS returned an invalid address");
            }

            if (!allowPrivate && !isPublicAddress(address)) {
                throw new IllegalArgumentException(
                        "Receiver hostname resolves to a non-public IP address");
            }
        }

        return List.of(addresses);
    }

    private boolean isPublicAddress(InetAddress address) {

        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }

        byte[] bytes = address.getAddress();

        if (bytes.length == 4) {
            return isPublicIpv4(bytes);
        }

        if (bytes.length == 16) {
            return isPublicIpv6(bytes);
        }

        return false;
    }

    private boolean isPublicIpv4(byte[] ip) {

        int a = ip[0] & 0xFF;
        int b = ip[1] & 0xFF;
        int c = ip[2] & 0xFF;

        if (a == 0 || a == 10 || a == 127 || a >= 224) {
            return false;
        }

        if (a == 100 && b >= 64 && b <= 127) {
            return false;
        }

        if (a == 169 && b == 254) {
            return false;
        }

        if (a == 172 && b >= 16 && b <= 31) {
            return false;
        }

        if (a == 192 && b == 168) {
            return false;
        }

        if (a == 192 && b == 0 && c == 0) {
            return false;
        }

        if (a == 192 && b == 0 && c == 2) {
            return false;
        }

        if (a == 192 && b == 88 && c == 99) {
            return false;
        }

        if (a == 198 && (b == 18 || b == 19)) {
            return false;
        }

        if (a == 198 && b == 51 && c == 100) {
            return false;
        }

        if (a == 203 && b == 0 && c == 113) {
            return false;
        }

        return true;
    }

    private boolean isPublicIpv6(byte[] ip) {

        int first = ip[0] & 0xFF;
        int second = ip[1] & 0xFF;

        // Global unicast IPv6 currently uses the 2000::/3 range.
        if ((first & 0xE0) != 0x20) {
            return false;
        }

        // Documentation range: 2001:db8::/32.
        if (first == 0x20
                && second == 0x01
                && (ip[2] & 0xFF) == 0x0D
                && (ip[3] & 0xFF) == 0xB8) {
            return false;
        }

        return true;
    }
}
