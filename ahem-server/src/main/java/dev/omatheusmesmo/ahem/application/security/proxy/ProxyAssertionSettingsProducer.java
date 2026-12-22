package dev.omatheusmesmo.ahem.application.security.proxy;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.quarkus.runtime.StartupEvent;

@ApplicationScoped
public class ProxyAssertionSettingsProducer {

    private static final Logger LOG = Logger.getLogger(ProxyAssertionSettingsProducer.class);

    private final ProxyAssertionConfig config;

    public ProxyAssertionSettingsProducer(ProxyAssertionConfig config) {
        this.config = config;
    }

    @Produces
    @Singleton
    ProxyAssertionSettings settings() {
        return ProxyAssertionSettings.from(config);
    }

    void onStart(@Observes StartupEvent started, ProxyAssertionSettings settings, ProxySigningKeys keys) {
        if (!settings.enabled()) {
            return;
        }
        if (settings.adminEmail().isEmpty()) {
            LOG.warn("Proxy assertions are verified, but ahem.security.proxy-assertion.admin-email is not set, so"
                    + " the administrator is bound to the proxy identity only if the account has an e-mail address.");
        }
        keys.refresh();
    }
}
