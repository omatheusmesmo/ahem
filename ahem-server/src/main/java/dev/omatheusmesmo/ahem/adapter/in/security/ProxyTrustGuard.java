package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.config.Config;

import io.quarkus.runtime.StartupEvent;

/**
 * Refuses to start when proxy forwarding is on and no trusted proxy is listed. Quarkus then accepts
 * X-Forwarded-For from every peer, so any client could choose the address that the rate limits and the audit
 * log record.
 */
@ApplicationScoped
public class ProxyTrustGuard {

    static final String PROXY_ADDRESS_FORWARDING = "quarkus.http.proxy.proxy-address-forwarding";
    static final String TRUSTED_PROXIES = "quarkus.http.proxy.trusted-proxies";

    private final Config config;

    public ProxyTrustGuard(Config config) {
        this.config = config;
    }

    void onStart(@Observes StartupEvent started) {
        boolean forwarding = config.getOptionalValue(PROXY_ADDRESS_FORWARDING, Boolean.class).orElse(false);
        List<String> trustedProxies = config.getOptionalValues(TRUSTED_PROXIES, String.class).orElse(List.of());
        verify(forwarding, trustedProxies);
    }

    static void verify(boolean forwarding, List<String> trustedProxies) {
        boolean anyTrustedProxy = trustedProxies.stream().anyMatch(proxy -> proxy != null && !proxy.isBlank());
        if (forwarding && !anyTrustedProxy) {
            throw new IllegalStateException("quarkus.http.proxy.proxy-address-forwarding is true but"
                    + " quarkus.http.proxy.trusted-proxies is empty. Without a list of trusted proxies Quarkus"
                    + " trusts every peer to set X-Forwarded-For, so any client could choose its own address for"
                    + " rate limits and the audit log. Set QUARKUS_HTTP_PROXY_TRUSTED_PROXIES to the address your"
                    + " proxy connects from, or turn QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING off.");
        }
    }
}
