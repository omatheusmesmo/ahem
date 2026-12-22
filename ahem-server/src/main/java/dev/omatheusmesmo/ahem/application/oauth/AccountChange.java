package dev.omatheusmesmo.ahem.application.oauth;

import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Network;

/**
 * Something happened to the connection of an account. Fired inside the transaction that writes it.
 */
record AccountChange(Kind kind, UUID accountId, Network network) {

    enum Kind {
        CONNECTED,
        REFRESHED,
        NEEDS_REAUTH,
        DISCONNECTED
    }
}
