package dev.omatheusmesmo.ahem.cli;

import jakarta.ws.rs.ProcessingException;

import dev.omatheusmesmo.ahem.client.ProxyRefusal;

/** Carries a refusal out of the REST client's response filter. */
final class ProxyRefusedException extends ProcessingException {

    private final transient ProxyRefusal refusal;

    ProxyRefusedException(ProxyRefusal refusal) {
        super(refusal.message());
        this.refusal = refusal;
    }

    static ProxyRefusal in(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ProxyRefusedException refused) {
                return refused.refusal;
            }
        }
        return null;
    }
}
