package dev.omatheusmesmo.ahem.application.security.proxy;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.ProxyIdentityBinding;
import dev.omatheusmesmo.ahem.domain.AppUser;

/**
 * The binding while there is a single user: one configured address for the administrator. Users with their own
 * e-mail address replace this adapter.
 */
@ApplicationScoped
class ConfiguredAdminEmailBinding implements ProxyIdentityBinding {

    private final ProxyAssertionSettings settings;

    ConfiguredAdminEmailBinding(ProxyAssertionSettings settings) {
        this.settings = settings;
    }

    @Override
    public Optional<String> boundEmail(AppUser user) {
        return settings.adminEmail();
    }
}
