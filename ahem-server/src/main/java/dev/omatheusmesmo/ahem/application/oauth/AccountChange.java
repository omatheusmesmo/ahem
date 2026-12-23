package dev.omatheusmesmo.ahem.application.oauth;

import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Something happened to the connection of an account. Fired inside the transaction that writes it.
 */
record AccountChange(Kind kind, UUID accountId, UUID ownerId, Network network) {

    static AccountChange of(Kind kind, SocialAccount account) {
        return new AccountChange(kind, account.id(), account.ownerId(), account.network());
    }

    enum Kind {
        CONNECTED,
        REFRESHED,
        NEEDS_REAUTH,
        DISCONNECTED
    }
}
