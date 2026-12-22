package dev.omatheusmesmo.ahem.cli;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;
import jakarta.ws.rs.core.HttpHeaders;

import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.Secret;

/** Adds the proxy headers to every API call and stops an answer that came from a proxy. */
final class ProxyClientFilter implements ClientRequestFilter, ClientResponseFilter {

    private final ServerConnection connection;
    private final Map<String, Secret> headers;

    ProxyClientFilter(ServerConnection connection, Map<String, Secret> headers) {
        this.connection = connection;
        this.headers = headers;
    }

    @Override
    public void filter(ClientRequestContext request) {
        headers.forEach((name, value) -> request.getHeaders().putSingle(name, value.reveal()));
        List<String> secret = new ArrayList<>();
        if (request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION)) {
            secret.add(HttpHeaders.AUTHORIZATION);
        }
        secret.addAll(headers.keySet());
        connection.traceRequest(request.getMethod(), request.getUri(), secret);
    }

    @Override
    public void filter(ClientRequestContext request, ClientResponseContext response) {
        if (response.getHeaders() == null) {
            return;
        }
        connection.traceResponse(response.getStatus());
        ProxyRefusal.detect(response.getStatus(), response.getHeaderString(HttpHeaders.CONTENT_TYPE),
                response.getHeaderString(HttpHeaders.LOCATION), false)
                .ifPresent(refusal -> {
                    throw new ProxyRefusedException(refusal);
                });
    }
}
