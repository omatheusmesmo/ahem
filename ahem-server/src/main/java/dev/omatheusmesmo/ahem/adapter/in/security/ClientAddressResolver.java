package dev.omatheusmesmo.ahem.adapter.in.security;

import io.vertx.core.http.HttpServerRequest;

/**
 * Resolves the client address from the request as Quarkus has already established it. Proxy trust is
 * a deployment decision made through the {@code quarkus.http.proxy.*} configuration, and Quarkus
 * reflects the resolved address in {@link HttpServerRequest#remoteAddress()}. When no remote address is
 * available the result is {@code unknown}, never {@code null}.
 */
public final class ClientAddressResolver {

    private static final String UNKNOWN = "unknown";

    private ClientAddressResolver() {
    }

    public static String resolve(HttpServerRequest request) {
        if (request == null || request.remoteAddress() == null) {
            return UNKNOWN;
        }
        String address = request.remoteAddress().hostAddress();
        return address == null || address.isBlank() ? UNKNOWN : address;
    }
}
