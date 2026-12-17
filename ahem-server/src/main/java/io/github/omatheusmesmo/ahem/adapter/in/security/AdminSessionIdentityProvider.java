package io.github.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.TrustedAuthenticationRequest;
import io.smallrye.mutiny.Uni;

/**
 * Restores the identity of a signed in session. The form mechanism has already decrypted and
 * verified the session cookie, so only the user name is left to check.
 */
@ApplicationScoped
public class AdminSessionIdentityProvider implements IdentityProvider<TrustedAuthenticationRequest> {

    private final AdminUser admin;

    public AdminSessionIdentityProvider(AdminUser admin) {
        this.admin = admin;
    }

    @Override
    public Class<TrustedAuthenticationRequest> getRequestType() {
        return TrustedAuthenticationRequest.class;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(TrustedAuthenticationRequest request,
            AuthenticationRequestContext context) {
        if (!admin.isAdmin(request.getPrincipal())) {
            return Uni.createFrom().failure(new AuthenticationFailedException("The session user no longer exists"));
        }
        return Uni.createFrom().item(admin.identity());
    }
}
