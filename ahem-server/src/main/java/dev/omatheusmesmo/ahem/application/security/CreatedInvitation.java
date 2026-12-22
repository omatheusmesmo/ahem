package dev.omatheusmesmo.ahem.application.security;

import dev.omatheusmesmo.ahem.domain.Invitation;

/**
 * A new invitation with the link that carries its token. The token exists only in this object: it is returned
 * once and never stored.
 */
public record CreatedInvitation(Invitation invitation, String link) {

    @Override
    public String toString() {
        return "CreatedInvitation[invitation=" + invitation.id() + ", link=***]";
    }
}
