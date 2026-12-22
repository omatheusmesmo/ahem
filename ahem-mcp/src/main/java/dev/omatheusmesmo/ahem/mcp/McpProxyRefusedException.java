package dev.omatheusmesmo.ahem.mcp;

import java.util.Map;

import jakarta.ws.rs.ProcessingException;

import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.Secret;

/** Carries a refusal, with the headers that were refused, out of the REST client's response filter. */
final class McpProxyRefusedException extends ProcessingException {

    private final transient ProxyRefusal refusal;
    private final transient Map<String, Secret> sent;

    McpProxyRefusedException(ProxyRefusal refusal, Map<String, Secret> sent) {
        super(refusal.message());
        this.refusal = refusal;
        this.sent = sent;
    }

    ProxyRefusal refusal() {
        return refusal;
    }

    Map<String, Secret> sent() {
        return sent;
    }
}
