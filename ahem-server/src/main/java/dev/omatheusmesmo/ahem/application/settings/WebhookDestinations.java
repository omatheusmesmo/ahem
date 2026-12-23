package dev.omatheusmesmo.ahem.application.settings;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

/**
 * Where a user other than the operator may have the server post to: a public host over HTTPS, so a webhook cannot
 * reach the machine or the network the server runs in. The name is resolved again before each delivery.
 */
public final class WebhookDestinations {

    private WebhookDestinations() {
    }

    public static boolean isPublicHttps(URI target) {
        if (!"https".equalsIgnoreCase(target.getScheme()) || target.getHost() == null
                || target.getUserInfo() != null) {
            return false;
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(target.getHost())) {
                if (!isPublic(address)) {
                    return false;
                }
            }
            return true;
        } catch (UnknownHostException unresolved) {
            return false;
        }
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        int first = Byte.toUnsignedInt(bytes[0]);
        int second = Byte.toUnsignedInt(bytes[1]);
        if (address instanceof Inet4Address) {
            boolean sharedAddressSpace = first == 100 && second >= 64 && second < 128;
            boolean benchmarking = first == 198 && (second == 18 || second == 19);
            return first != 0 && first < 224 && !sharedAddressSpace && !benchmarking;
        }
        return address instanceof Inet6Address && (first & 0xE0) == 0x20 && !(first == 0x20 && second == 0x02);
    }
}
