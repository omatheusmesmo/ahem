package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderIndex;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;

@ApplicationScoped
class YouTubePublishingAuth {

    private final CredentialVault vault;
    private final AccountService accounts;
    private final OAuthProviderIndex providers;

    YouTubePublishingAuth(CredentialVault vault, AccountService accounts, OAuthProviderIndex providers) {
        this.vault = vault;
        this.accounts = accounts;
        this.providers = providers;
    }

    <T> T call(UUID accountId, Function<String, T> operation) {
        try {
            return operation.apply(bearer(accountId));
        } catch (WebApplicationException failure) {
            if (failure.getResponse().getStatus() != 401) {
                throw failure;
            }
            refreshOnce(accountId);
            try {
                return operation.apply(bearer(accountId));
            } catch (WebApplicationException secondFailure) {
                if (secondFailure.getResponse().getStatus() == 401) {
                    accounts.markNeedsReauth(accountId);
                }
                throw secondFailure;
            }
        }
    }

    private void refreshOnce(UUID accountId) {
        OAuthProviderPort provider = providers.require(accounts.findByIdAcrossOwners(accountId).orElseThrow().network());
        Credential refresh = vault.read(accountId, CredentialKind.REFRESH_TOKEN)
                .orElseThrow(() -> new IllegalStateException("Missing refresh token for account " + accountId));
        try {
            OAuthTokens tokens = provider.refresh(refresh.secret());
            accounts.storeRefreshedTokens(accountId, tokens);
        } catch (RuntimeException failure) {
            accounts.markNeedsReauth(accountId);
            throw failure;
        }
    }

    private String bearer(UUID accountId) {
        Optional<Credential> access = vault.read(accountId, CredentialKind.ACCESS_TOKEN);
        Secret token = access.orElseThrow(() -> new IllegalStateException("Missing access token for account "
                + accountId)).secret();
        return "Bearer " + token.reveal();
    }
}
