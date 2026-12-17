package io.github.omatheusmesmo.ahem.adapter.in.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.github.omatheusmesmo.ahem.domain.Role;
import io.quarkus.elytron.security.common.BcryptUtil;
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

    private static final Pattern BCRYPT_HASH = Pattern.compile("\\$2[abxy]?\\$\\d{2}\\$[./A-Za-z0-9]{53}");
    private static final String CURRENT_BCRYPT_PREFIX = "$2b$";
    private static final String ACCEPTED_BCRYPT_PREFIX = "$2a$";

    private final AdminConfig config;

    public AdminUser(AdminConfig config) {
        this.config = config;
    }

    /**
     * A malformed hash stops the server at startup, instead of failing every sign in later.
     */
    void onStart(@Observes StartupEvent started) {
        passwordHash().ifPresent(hash -> {
            if (!BCRYPT_HASH.matcher(hash).matches()) {
                throw new IllegalStateException("ahem.admin.password-hash is not a bcrypt hash in modular crypt"
                        + " format. It starts with $2a$, $2b$ or $2y$, then the cost, then 53 characters."
                        + " In a Compose .env file the value needs single quotes.");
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
        boolean passwordMatches = BcryptUtil.matches(password, verifiable(hash.get()));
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

    /**
     * Current tools write the {@code $2b$} prefix, which the bcrypt implementation of the platform
     * does not know. For passwords of ordinary length it is the same algorithm as {@code $2a$}.
     */
    private static String verifiable(String hash) {
        return hash.startsWith(CURRENT_BCRYPT_PREFIX)
                ? ACCEPTED_BCRYPT_PREFIX + hash.substring(CURRENT_BCRYPT_PREFIX.length())
                : hash;
    }
}
