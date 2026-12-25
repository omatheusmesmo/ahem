package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * What a security alert may say about the account of an audit event. It travels with the event in memory only and is
 * never stored or logged, because a handle and a display name are profile data that a disconnect must purge. The
 * string form leaves both out.
 */
public record AuditedAccount(UUID ownerId, Network network, String handle, String displayName) {

    public AuditedAccount {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(network, "network");
    }

    public static AuditedAccount of(SocialAccount account) {
        return new AuditedAccount(account.ownerId(), account.network(), account.handle(), account.displayName());
    }

    @Override
    public String toString() {
        return "AuditedAccount[network=" + network + "]";
    }
}
