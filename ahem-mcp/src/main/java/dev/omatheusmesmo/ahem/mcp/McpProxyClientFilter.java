package dev.omatheusmesmo.ahem.mcp;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;
import jakarta.ws.rs.core.HttpHeaders;

import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.Secret;

/** Adds the proxy headers to every call to the server and stops an answer that came from a proxy. */
@ApplicationScoped
public class McpProxyClientFilter implements ClientRequestFilter, ClientResponseFilter {

    private static final String SENT = McpProxyClientFilter.class.getName() + ".sent";

    private final McpProxy proxy;

    McpProxyClientFilter(McpProxy proxy) {
        this.proxy = proxy;
    }

    @Override
    public void filter(ClientRequestContext request) {
        Map<String, Secret> headers = proxy.credentials().headers();
        headers.forEach((name, value) -> request.getHeaders().putSingle(name, value.reveal()));
        request.setProperty(SENT, new SentHeaders(headers));
    }

    @Override
    public void filter(ClientRequestContext request, ClientResponseContext response) {
        if (response.getHeaders() == null) {
            return;
        }
        ProxyRefusal.detect(response.getStatus(), response.getHeaderString(HttpHeaders.CONTENT_TYPE),
                response.getHeaderString(HttpHeaders.LOCATION), false)
                .ifPresent(refusal -> {
                    throw new McpProxyRefusedException(refusal, sentWith(request));
                });
    }

    private static Map<String, Secret> sentWith(ClientRequestContext request) {
        return request.getProperty(SENT) instanceof SentHeaders sent ? sent.values() : Map.of();
    }

    private record SentHeaders(Map<String, Secret> values) {
    }
}
