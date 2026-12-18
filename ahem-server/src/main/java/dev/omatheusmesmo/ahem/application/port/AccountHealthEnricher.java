package dev.omatheusmesmo.ahem.application.port;

import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.domain.Network;

/**
 * Adds network-specific facts to an account health row. Credential expiry stays in
 * {@link dev.omatheusmesmo.ahem.application.oauth.AccountService}.
 */
public interface AccountHealthEnricher {

    Network network();

    AccountHealth enrich(AccountHealth health);
}
