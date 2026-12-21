package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.SocketAddress;

class ClientAddressResolverTest {

    @Test
    void resolvesTheRemoteAddressOfTheRequest() {
        SocketAddress peer = mock(SocketAddress.class);
        when(peer.hostAddress()).thenReturn("203.0.113.7");
        HttpServerRequest request = mock(HttpServerRequest.class);
        when(request.remoteAddress()).thenReturn(peer);

        assertEquals("203.0.113.7", ClientAddressResolver.resolve(request));
    }

    @Test
    void reportsUnknownWhenThereIsNoRequest() {
        assertEquals("unknown", ClientAddressResolver.resolve(null));
    }

    @Test
    void reportsUnknownWhenTheRequestHasNoRemoteAddress() {
        HttpServerRequest request = mock(HttpServerRequest.class);

        assertEquals("unknown", ClientAddressResolver.resolve(request));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    void reportsUnknownWhenTheRemoteAddressHasNoHost(String host) {
        SocketAddress peer = mock(SocketAddress.class);
        when(peer.hostAddress()).thenReturn(host);
        HttpServerRequest request = mock(HttpServerRequest.class);
        when(request.remoteAddress()).thenReturn(peer);

        assertEquals("unknown", ClientAddressResolver.resolve(request));
    }
}
