package dev.omatheusmesmo.ahem.adapter.out.network;

import java.util.UUID;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import dev.omatheusmesmo.ahem.application.oauth.AccountTokenRefresher;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Calls a network with the access token of an account and, when the answer is 401, once more with a
 * renewed one.
 */
@ApplicationScoped
public class PublishingAuth {

    private final CredentialVault vault;
    private final AccountTokenRefresher refresher;

    public PublishingAuth(CredentialVault vault, AccountTokenRefresher refresher) {
        this.vault = vault;
        this.refresher = refresher;
    }

    public <T> T call(UUID accountId, Function<String, T> operation) {
        Secret used = accessToken(accountId);
        try {
            return operation.apply(bearer(used));
        } catch (WebApplicationException failure) {
            if (failure.getResponse().getStatus() != 401 || !refresher.refresh(accountId, used)) {
                throw failure;
            }
            Secret renewed = accessToken(accountId);
            try {
                return operation.apply(bearer(renewed));
            } catch (WebApplicationException secondFailure) {
                if (secondFailure.getResponse().getStatus() == 401) {
                    refresher.markRefused(accountId, renewed);
                }
                throw secondFailure;
            }
        }
    }

    private Secret accessToken(UUID accountId) {
        return vault.read(accountId, CredentialKind.ACCESS_TOKEN)
                .orElseThrow(() -> new IllegalStateException("Missing access token for account " + accountId))
                .secret();
    }

    private static String bearer(Secret token) {
        return "Bearer " + token.reveal();
    }
}
