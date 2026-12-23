package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;
import java.util.UUID;

/**
 * The user the current request acts for, if it is authenticated. Empty outside a request and for anonymous ones.
 */
public interface ActingUser {

    Optional<UUID> userId();

    /** Whether the credential of the request may administer the instance. */
    boolean isInstanceAdmin();
}
