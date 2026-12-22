package dev.omatheusmesmo.ahem.application.security.proxy;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.ProxyIdentityBinding;
import dev.omatheusmesmo.ahem.domain.AppUser;

/**
 * Each user is bound to the address of their own account. A configured address takes the place of it for the
 * bootstrap administrator, who is the only account that can exist without one.
 */
@ApplicationScoped
class UserEmailBinding implements ProxyIdentityBinding {

    private final ProxyAssertionSettings settings;
    private final AppUserRepository users;

    UserEmailBinding(ProxyAssertionSettings settings, AppUserRepository users) {
        this.settings = settings;
        this.users = users;
    }

    @Override
    public Optional<String> boundEmail(AppUser user) {
        return settings.adminEmail()
                .filter(configured -> isBootstrapAdmin(user))
                .or(() -> Optional.ofNullable(user.account().email()));
    }

    private boolean isBootstrapAdmin(AppUser user) {
        return users.findBootstrapAdmin().filter(admin -> admin.id().equals(user.id())).isPresent();
    }
}
