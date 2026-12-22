package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;

import dev.omatheusmesmo.ahem.application.security.AppUserService;
import io.quarkus.runtime.StartupEvent;

/**
 * Makes sure the bootstrap administrator exists before anything that needs an owner, such as the bootstrap API
 * key. Once it has a password, {@code ahem.admin.*} is ignored for authentication.
 */
@ApplicationScoped
public class AppUserBootstrap {

    private final AdminConfig config;
    private final AppUserService users;

    public AppUserBootstrap(AdminConfig config, AppUserService users) {
        this.config = config;
        this.users = users;
    }

    void onStart(@Observes @Priority(Interceptor.Priority.APPLICATION - 100) StartupEvent started) {
        users.ensureBootstrapAdmin(config.username(), config.passwordHash().orElse(null),
                config.email().orElse(null));
    }
}
