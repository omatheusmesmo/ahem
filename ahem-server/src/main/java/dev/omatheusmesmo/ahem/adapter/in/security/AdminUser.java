package dev.omatheusmesmo.ahem.adapter.in.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;

/**
 * The single web UI user, defined in the configuration. It holds every role, because it is the human
 * who approves.
 */
@ApplicationScoped
public class AdminUser {

    private final AdminConfig config;
    private final Argon2idPasswordHasher hasher;

    public AdminUser(AdminConfig config, Argon2idPasswordHasher hasher) {
        this.config = config;
        this.hasher = hasher;
    }

    /**
     * A malformed hash stops the server at startup, instead of failing every sign in later.
     */
    void onStart(@Observes StartupEvent started) {
        passwordHash().ifPresent(hash -> {
            if (!hasher.isValidPhcHash(hash)) {
                throw new IllegalStateException("ahem.admin.password-hash is not a valid Argon2id PHC hash"
                        + " ($argon2id$v=19$m=...,t=...,p=...$<salt>$<hash>) with at least a 16-byte salt and"
                        + " 32-byte hash. In a Compose .env file the value needs single quotes.");
            }
        });
    }

    /**
     * The password is always checked, also for a wrong user name, so that the response time does not
     * tell whether the user name was right.
     */
    public boolean matches(String username, char[] password) {
        Optional<String> hash = passwordHash();
        if (hash.isEmpty()) {
            return false;
        }
        boolean passwordMatches = hasher.verify(password, hash.get());
        return isAdmin(username) && passwordMatches;
    }

    public boolean isAdmin(String username) {
        return passwordHash().isPresent() && username != null
                && MessageDigest.isEqual(username.getBytes(StandardCharsets.UTF_8),
                        config.username().getBytes(StandardCharsets.UTF_8));
    }

    public SecurityIdentity identity() {
        QuarkusSecurityIdentity.Builder identity = QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal(config.username()));
        Role.ADMIN.implied().stream().map(Role::roleName).forEach(identity::addRole);
        return identity.build();
    }

    private Optional<String> passwordHash() {
        return config.passwordHash().map(String::strip).filter(hash -> !hash.isEmpty());
    }
}
