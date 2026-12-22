package dev.omatheusmesmo.ahem.application.security.proxy;

import java.security.interfaces.RSAPublicKey;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Decides on one assertion. With a cached key the future is already complete and no I/O happens. Only a key id that
 * is not cached waits for a fetch.
 */
@ApplicationScoped
public class ProxyAssertionService {

    private final ProxyAssertionVerifier verifier;
    private final ProxySigningKeys keys;

    public ProxyAssertionService(ProxyAssertionVerifier verifier, ProxySigningKeys keys) {
        this.verifier = verifier;
        this.keys = keys;
    }

    public CompletableFuture<ProxyAssertionResult> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return CompletableFuture.completedFuture(
                    new ProxyAssertionResult.Rejected(ProxyAssertionResult.Reason.MISSING, ""));
        }
        return switch (verifier.parse(token.strip())) {
            case ProxyAssertionVerifier.Unreadable unreadable ->
                CompletableFuture.completedFuture(unreadable.rejection());
            case ProxyAssertionVerifier.Parsed parsed -> verify(parsed.assertion());
        };
    }

    private CompletableFuture<ProxyAssertionResult> verify(ParsedAssertion assertion) {
        Optional<RSAPublicKey> cached = keys.find(assertion.keyId());
        if (cached.isPresent()) {
            keys.refreshIfStale();
            return CompletableFuture.completedFuture(verifier.verify(assertion, cached.get()));
        }
        return keys.refresh().thenApply(ignored -> keys.find(assertion.keyId())
                .map(key -> verifier.verify(assertion, key))
                .orElseGet(() -> unknownKey(assertion)));
    }

    private ProxyAssertionResult unknownKey(ParsedAssertion assertion) {
        ProxyAssertionResult.Reason reason = keys.loaded()
                ? ProxyAssertionResult.Reason.UNKNOWN_KEY
                : ProxyAssertionResult.Reason.KEYS_UNAVAILABLE;
        return new ProxyAssertionResult.Rejected(reason, ProxyAssertionVerifier.printable(assertion.keyId()));
    }
}
