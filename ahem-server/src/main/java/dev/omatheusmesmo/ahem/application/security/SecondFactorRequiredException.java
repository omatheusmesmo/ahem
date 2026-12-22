package dev.omatheusmesmo.ahem.application.security;

import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * The action would create lasting access, and the account that asks has no second factor yet.
 */
public class SecondFactorRequiredException extends DomainException {

    public SecondFactorRequiredException() {
        super("Enrol TOTP first: sign in to the web UI, set up the second factor under Security, then invite.");
    }
}
