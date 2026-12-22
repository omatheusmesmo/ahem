package dev.omatheusmesmo.ahem.client;

import java.net.URI;

/** Proxy credentials are for one origin only: the configured server. */
public final class Origins {

    private Origins() {
    }

    public static boolean same(URI left, URI right) {
        return left.getScheme() != null && left.getScheme().equalsIgnoreCase(right.getScheme())
                && left.getHost() != null && left.getHost().equalsIgnoreCase(right.getHost())
                && port(left) == port(right);
    }

    private static int port(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }
}
