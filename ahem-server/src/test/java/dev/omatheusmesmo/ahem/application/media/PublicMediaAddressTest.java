package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;

class PublicMediaAddressTest {

    private final PublicMediaConfig media = mock(PublicMediaConfig.class);
    private final OAuthConfig oauth = mock(OAuthConfig.class);

    @Test
    void isTheAddressUsersReachAhemAtWhenNoMediaAddressIsSet() {
        when(media.baseUrl()).thenReturn(Optional.empty());
        when(oauth.publicBaseUrl()).thenReturn("https://ahem.example.com/");

        assertEquals("https://ahem.example.com", new PublicMediaAddress(media, oauth).baseUrl());
    }

    @Test
    void isTheMediaAddressWhenOneIsSet() {
        when(media.baseUrl()).thenReturn(Optional.of("https://media.example.com//"));
        when(oauth.publicBaseUrl()).thenReturn("https://ahem.tailnet.ts.net");

        assertEquals("https://media.example.com", new PublicMediaAddress(media, oauth).baseUrl());
    }
}
