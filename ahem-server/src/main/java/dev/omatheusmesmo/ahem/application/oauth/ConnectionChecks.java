package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.media.PublicMediaAddress;
import dev.omatheusmesmo.ahem.application.media.PublicMediaNetworks;
import dev.omatheusmesmo.ahem.domain.Network;

/**
 * What can be checked about a connection without calling the network. A check blocks only where the network
 * documents that it refuses the address (ADR 0008, "Redirect URI rules"); the rest is advice.
 */
@ApplicationScoped
public class ConnectionChecks {

    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");

    private final OAuthConfig config;
    private final PublicMediaAddress mediaAddress;

    ConnectionChecks(OAuthConfig config, PublicMediaAddress mediaAddress) {
        this.config = config;
        this.mediaAddress = mediaAddress;
    }

    /**
     * @param administrator whether the reader can change the server settings
     */
    public List<ConnectionCheck> check(Network network, boolean administrator) {
        List<ConnectionCheck> found = new ArrayList<>();
        callback(network, administrator, found);
        if (PublicMediaNetworks.requiresGateway(network) && !reachableByNetworks(mediaAddress.baseUrl())) {
            found.add(new ConnectionCheck(true,
                    human(network) + " downloads your images and videos from the public media address, which is not an"
                            + " https address it can reach.",
                    fix(administrator, "Set AHEM_PUBLIC_MEDIA_BASE_URL to a public https address of this server."
                            + " Only the /public/media/ path has to be reachable from the internet.")));
        }
        return found;
    }

    public boolean blocked(Network network) {
        return check(network, false).stream().anyMatch(ConnectionCheck::blocking);
    }

    private void callback(Network network, boolean administrator, List<ConnectionCheck> found) {
        URI address = parse(NetworkClientSettings.callbackUrl(config, network));
        if (address == null) {
            found.add(new ConnectionCheck(true, "The callback address is not an http or https address.",
                    fix(administrator, "Set AHEM_PUBLIC_BASE_URL to the address you open Ahem at.")));
            return;
        }
        boolean http = "http".equalsIgnoreCase(address.getScheme());
        boolean loopback = loopback(address.getHost());
        if (http && !loopback) {
            found.add(new ConnectionCheck(true,
                    human(network) + " accepts only an https callback address, and this server's is http.",
                    fix(administrator, "Set AHEM_PUBLIC_BASE_URL to the https address you open Ahem at.")));
        } else if (network == Network.YOUTUBE && !loopback && ipLiteral(address.getHost())) {
            found.add(new ConnectionCheck(true, "Google does not accept an IP address as the callback host.",
                    fix(administrator, "Set AHEM_PUBLIC_BASE_URL to a host name.")));
        } else if (network == Network.X && http && "localhost".equalsIgnoreCase(address.getHost())) {
            found.add(new ConnectionCheck(false, "X documents 127.0.0.1, not localhost, for a callback on this"
                    + " machine.",
                    fix(administrator, "If X refuses the address, use 127.0.0.1 in AHEM_PUBLIC_BASE_URL and open Ahem"
                            + " at that address.")));
        } else if (http && (network == Network.LINKEDIN || network == Network.INSTAGRAM)) {
            found.add(new ConnectionCheck(false, human(network) + " documents an https callback address and may"
                    + " refuse a local http one.",
                    fix(administrator, "If it does, set AHEM_PUBLIC_BASE_URL to an https address.")));
        }
    }

    private static boolean reachableByNetworks(String baseUrl) {
        URI address = parse(baseUrl);
        return address != null && "https".equalsIgnoreCase(address.getScheme()) && !loopback(address.getHost());
    }

    private static URI parse(String value) {
        try {
            URI address = URI.create(value.strip());
            String scheme = address.getScheme();
            boolean web = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
            return web && address.getHost() != null ? address : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static boolean loopback(String host) {
        return "localhost".equalsIgnoreCase(host) || "[::1]".equals(host)
                || (host.startsWith("127.") && IPV4.matcher(host).matches());
    }

    private static boolean ipLiteral(String host) {
        return host.startsWith("[") || IPV4.matcher(host).matches();
    }

    private static String fix(boolean administrator, String change) {
        return administrator ? change : "Ask the administrator to fix the server's address.";
    }

    private static String human(Network network) {
        return switch (network) {
            case X -> "X";
            case LINKEDIN -> "LinkedIn";
            case INSTAGRAM -> "Instagram";
            case YOUTUBE -> "YouTube";
        };
    }
}
