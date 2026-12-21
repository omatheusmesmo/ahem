package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ProxyTrustGuardTest {

    @Test
    void forwardingWithoutAnyTrustedProxyStopsTheStartup() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> ProxyTrustGuard.verify(true, List.of()));

        assertTrue(refused.getMessage().contains("quarkus.http.proxy.trusted-proxies"));
        assertTrue(refused.getMessage().contains("QUARKUS_HTTP_PROXY_TRUSTED_PROXIES"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    void blankTrustedProxyEntriesCountAsNoTrustedProxy(String entry) {
        assertThrows(IllegalStateException.class,
                () -> ProxyTrustGuard.verify(true, Arrays.asList(entry)));
    }

    @Test
    void forwardingWithATrustedProxyStartsTheServer() {
        assertDoesNotThrow(() -> ProxyTrustGuard.verify(true, List.of("172.18.0.1")));
    }

    @Test
    void forwardingOffStartsTheServerWithoutTrustedProxies() {
        assertDoesNotThrow(() -> ProxyTrustGuard.verify(false, List.of()));
    }

    @Test
    void startupReadsTheForwardingFlagAndTheTrustedProxiesFromConfig() {
        Config forwardingWithoutProxies = mock(Config.class);
        when(forwardingWithoutProxies.getOptionalValue("quarkus.http.proxy.proxy-address-forwarding", Boolean.class))
                .thenReturn(Optional.of(true));
        assertThrows(IllegalStateException.class,
                () -> new ProxyTrustGuard(forwardingWithoutProxies).onStart(null));

        Config forwardingWithProxy = mock(Config.class);
        when(forwardingWithProxy.getOptionalValue("quarkus.http.proxy.proxy-address-forwarding", Boolean.class))
                .thenReturn(Optional.of(true));
        when(forwardingWithProxy.getOptionalValues("quarkus.http.proxy.trusted-proxies", String.class))
                .thenReturn(Optional.of(List.of("127.0.0.1")));
        assertDoesNotThrow(() -> new ProxyTrustGuard(forwardingWithProxy).onStart(null));
    }
}
