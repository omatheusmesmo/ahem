package dev.omatheusmesmo.ahem.adapter.in.security;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;

import io.quarkiverse.bucket4j.runtime.resolver.IdentityResolver;
import io.vertx.ext.web.RoutingContext;

/**
 * Keys rate-limit buckets by client address. One host can use every address of its IPv6 /64, so all
 * IPv6 addresses of a /64 share one key. IPv4 addresses are keyed one by one. Used by the
 * {@code @RateLimited} annotation and, through {@link #groupedKey(String)}, by the route filter.
 */
@RequestScoped
public class ClientAddressPrefixResolver implements IdentityResolver {

    private static final HexFormat HEX = HexFormat.of();
    private static final int IPV6_PREFIX_BYTES = 8;
    private static final String UNKNOWN = "unknown";

    private final RoutingContext context;

    @Inject
    ClientAddressPrefixResolver(RoutingContext context) {
        this.context = context;
    }

    @Override
    public String getIdentityKey() {
        return groupedKey(ClientAddressResolver.resolve(context.request()));
    }

    static String groupedKey(String address) {
        if (address == null || address.isBlank() || UNKNOWN.equals(address)) {
            return UNKNOWN;
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            if (parsed instanceof Inet6Address) {
                byte[] bytes = parsed.getAddress();
                byte[] prefix = new byte[IPV6_PREFIX_BYTES];
                System.arraycopy(bytes, 0, prefix, 0, IPV6_PREFIX_BYTES);
                return "v6:" + HEX.formatHex(prefix);
            }
            return "v4:" + parsed.getHostAddress();
        } catch (UnknownHostException invalid) {
            return UNKNOWN;
        }
    }
}
