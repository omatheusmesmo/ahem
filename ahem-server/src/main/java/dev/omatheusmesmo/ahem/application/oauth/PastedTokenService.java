package dev.omatheusmesmo.ahem.application.oauth;

import java.util.Objects;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Connects an account with a token its owner generated at the network (ADR 0008): no OAuth callback and no app
 * secret. The network names the account before anything is stored.
 */
@ApplicationScoped
public class PastedTokenService {

    private static final Logger LOG = Logger.getLogger(PastedTokenService.class);

    private final OAuthProviderIndex providers;
    private final AccountService accounts;

    PastedTokenService(OAuthProviderIndex providers, AccountService accounts) {
        this.providers = providers;
        this.accounts = accounts;
    }

    public boolean accepts(Network network) {
        OAuthProviderPort provider = providers.all().get(network);
        return provider != null && provider.acceptsPastedToken();
    }

    /**
     * @throws ResourceNotFoundException when the network takes no pasted token
     * @throws PastedTokenRefusedException when the network does not name an account that can publish
     */
    public SocialAccount connect(UUID ownerId, Network network, Secret token) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(token, "token");
        String slug = NetworkClientSettings.slug(network);
        if (!accepts(network)) {
            throw new ResourceNotFoundException("There is no connection with a pasted token for " + slug);
        }
        OAuthProviderPort provider = providers.require(network);
        OAuthIdentity identity = identify(provider, slug, token);
        return accounts.upsertConnectedAccount(ownerId, null, network, identity, provider.pastedTokens(token, identity));
    }

    private static OAuthIdentity identify(OAuthProviderPort provider, String slug, Secret token) {
        try {
            return provider.fetchIdentity(token);
        } catch (OAuthProviderException refused) {
            throw new PastedTokenRefusedException(refused.getMessage(), refused.failure());
        } catch (RuntimeException failure) {
            LOG.warnf("A pasted token for %s was not accepted (%s)", slug, failure.getClass().getSimpleName());
            throw new PastedTokenRefusedException("The token was not accepted, or " + slug
                    + " could not be reached. Generate a new token and paste it again.", ConnectionFailure.UNKNOWN);
        }
    }
}
