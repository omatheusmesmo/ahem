package io.github.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest;
import io.smallrye.mutiny.Uni;

/**
 * Checks the user name and password posted to the login form.
 */
@ApplicationScoped
public class AdminPasswordIdentityProvider implements IdentityProvider<UsernamePasswordAuthenticationRequest> {

    private final AdminUser admin;

    public AdminPasswordIdentityProvider(AdminUser admin) {
        this.admin = admin;
    }

    @Override
    public Class<UsernamePasswordAuthenticationRequest> getRequestType() {
        return UsernamePasswordAuthenticationRequest.class;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(UsernamePasswordAuthenticationRequest request,
            AuthenticationRequestContext context) {
        return context.runBlocking(() -> {
            if (!admin.matches(request.getUsername(), request.getPassword().getPassword())) {
                throw new AuthenticationFailedException("Wrong user name or password");
            }
            return admin.identity();
        });
    }
}
