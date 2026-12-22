package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;

import dev.omatheusmesmo.ahem.domain.AppUser;

/**
 * Says which proxy identity may sign in as a user.
 */
public interface ProxyIdentityBinding {

    /**
     * The e-mail address the proxy assertion must carry for this user, or empty when the user is not bound.
     */
    Optional<String> boundEmail(AppUser user);
}
