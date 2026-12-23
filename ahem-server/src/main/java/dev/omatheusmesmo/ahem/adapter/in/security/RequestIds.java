package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.Config;

import dev.omatheusmesmo.ahem.application.logging.LoggingConfig;
import io.vertx.core.http.HttpServerRequest;

/**
 * Gives every request an id. The id of the reverse proxy is kept when the request comes from a trusted one, so that
 * the logs of both can be read together. Everybody else gets a new id: a client must not be able to choose the id
 * that its requests, or those of somebody else, are logged under.
 */
@ApplicationScoped
public class RequestIds {

    private static final String TRUSTED_PROXY_HEADER = "X-Forwarded-Trusted-Proxy";
    private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final Config config;
    private final LoggingConfig logging;

    public RequestIds(Config config, LoggingConfig logging) {
        this.config = config;
        this.logging = logging;
    }

    String idOf(HttpServerRequest request) {
        return fromTrustedProxy(request).orElseGet(() -> UUID.randomUUID().toString());
    }

    private Optional<String> fromTrustedProxy(HttpServerRequest request) {
        if (!forwardingEnabled() || !comesFromTrustedProxy(request)) {
            return Optional.empty();
        }
        return Optional.ofNullable(request.getHeader(logging.requestIdHeader()))
                .filter(id -> ACCEPTED.matcher(id).matches());
    }

    /**
     * Quarkus sets the header itself, replacing whatever the client sent, but only while forwarding is on and only
     * once the forwarded address has been worked out. Reading the remote address makes it do so.
     */
    private static boolean comesFromTrustedProxy(HttpServerRequest request) {
        request.remoteAddress();
        return Boolean.parseBoolean(request.getHeader(TRUSTED_PROXY_HEADER));
    }

    private boolean forwardingEnabled() {
        return config.getOptionalValue(ProxyTrustGuard.PROXY_ADDRESS_FORWARDING, Boolean.class).orElse(false);
    }
}
