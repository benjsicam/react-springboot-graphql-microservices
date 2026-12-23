package io.github.benjsicam.blog.gateway.web;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.security.web.util.matcher.IpAddressMatcher;

/**
 * Which address a request comes from, for the rate limits, which count per client address. Behind a load balancer the
 * peer is the proxy, and the client's address is in the X-Forwarded-For header, which each proxy appends to: the
 * proxies to believe come from TRUST_PROXY, as in the other implementations of the blog:
 * <ul>
 * <li>unset or {@code false}: none, the client is the peer;</li>
 * <li>{@code true}: every proxy, the client is the first address of the header;</li>
 * <li>a number: that many hops ({@code 1}: the address that the nearest proxy appended);</li>
 * <li>otherwise a comma-separated list of proxy addresses or CIDRs, or of the names {@code loopback},
 * {@code linklocal} and {@code uniquelocal}.</li>
 * </ul>
 * Set it only to proxies that set the header, or clients can pick their own address.
 */
public final class ClientAddresses {

    private static final Pattern HOPS = Pattern.compile("^\\d+$");

    // Only IP literals are matched against the trusted ranges: anything else in the header is not an address
    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9a-fA-F:.]+$");

    private final boolean trustAll;

    private final int trustedHops;

    private final List<IpAddressMatcher> trustedProxies;

    public ClientAddresses(String trustProxy) {
        String value = trustProxy == null ? "" : trustProxy.trim();
        this.trustAll = value.equals("true");
        this.trustedHops = HOPS.matcher(value).matches() ? Integer.parseInt(value) : 0;
        this.trustedProxies = new ArrayList<>();
        if (!trustAll && !HOPS.matcher(value).matches() && !value.isEmpty() && !value.equals("false")) {
            for (String entry : value.split(",")) {
                for (String range : ranges(entry.trim())) {
                    trustedProxies.add(new IpAddressMatcher(range));
                }
            }
        }
    }

    /**
     * The client's address: walking from the peer back through the addresses the proxies forwarded, the first one that
     * is not a trusted proxy, or the last one.
     */
    public String clientAddress(String peerAddress, String forwardedFor) {
        List<String> chain = new ArrayList<>();
        chain.add(peerAddress);
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            String[] forwarded = forwardedFor.split(",");
            // The nearest proxy appended the last address: it is the next hop back from the peer
            for (int i = forwarded.length - 1; i >= 0; i--) {
                chain.add(forwarded[i].trim());
            }
        }
        for (int hop = 0; hop < chain.size() - 1; hop++) {
            if (!trusts(chain.get(hop), hop)) {
                return chain.get(hop);
            }
        }
        return chain.get(chain.size() - 1);
    }

    private boolean trusts(String address, int hop) {
        if (trustAll) {
            return true;
        }
        if (trustedHops > 0) {
            return hop < trustedHops;
        }
        if (!IP_LITERAL.matcher(address).matches()) {
            return false;
        }
        for (IpAddressMatcher proxy : trustedProxies) {
            if (proxy.matches(address)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> ranges(String entry) {
        return switch (entry) {
            case "loopback" -> List.of("127.0.0.1/8", "::1/128");
            case "linklocal" -> List.of("169.254.0.0/16", "fe80::/10");
            case "uniquelocal" -> List.of("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "fc00::/7");
            default -> List.of(entry);
        };
    }
}
