package dev.omatheusmesmo.ahem.cli;

import dev.omatheusmesmo.ahem.client.ProxyRefusal;

/** A proxy answered, so the request never reached Ahem. */
final class ProxyRefusedCliException extends CliException {

    private final boolean retryable;

    ProxyRefusedCliException(int exitCode, ProxyRefusal refusal) {
        super(exitCode, refusal.status(), ProxyRefusal.TITLE, refusal.message());
        this.retryable = refusal.retryable();
    }

    boolean retryable() {
        return retryable;
    }
}
