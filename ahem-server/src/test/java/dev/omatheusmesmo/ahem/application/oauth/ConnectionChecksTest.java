package dev.omatheusmesmo.ahem.application.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.omatheusmesmo.ahem.application.media.PublicMediaAddress;
import dev.omatheusmesmo.ahem.domain.Network;

class ConnectionChecksTest {

    private final OAuthConfig config = mock(OAuthConfig.class);
    private final PublicMediaAddress media = mock(PublicMediaAddress.class);
    private final ConnectionChecks checks = new ConnectionChecks(config, media);

    @ParameterizedTest
    @CsvSource({
            "X,https://ahem.tailnet.ts.net,false,0",
            "X,http://127.0.0.1:8080,false,0",
            "X,http://[::1]:8080,false,0",
            "X,http://localhost:8080,false,1",
            "X,http://ahem.example.com,true,1",
            "X,http://127.example.com,true,1",
            "LINKEDIN,http://localhost:8080,false,1",
            "LINKEDIN,http://192.168.1.10:8080,true,1",
            "YOUTUBE,http://localhost:8080,false,0",
            "YOUTUBE,https://192.168.1.10,true,1",
            "YOUTUBE,https://127.0.0.1,false,0",
            "YOUTUBE,ahem.example.com,true,1"
    })
    void theCallbackAddressIsJudgedByWhatEachNetworkDocuments(Network network, String address, boolean blocked,
            int findings) {
        when(config.publicBaseUrl()).thenReturn(address);
        when(media.baseUrl()).thenReturn("https://media.example.com");

        assertEquals(findings, checks.check(network, true).size());
        assertEquals(blocked, checks.blocked(network));
    }

    @Test
    void onlyInstagramNeedsAMediaAddressThatCanBeReached() {
        when(config.publicBaseUrl()).thenReturn("https://ahem.tailnet.ts.net");
        for (String unreachable : List.of("http://media.example.com", "https://localhost:8443", "")) {
            when(media.baseUrl()).thenReturn(unreachable);

            assertTrue(checks.blocked(Network.INSTAGRAM), unreachable);
            assertFalse(checks.blocked(Network.X), unreachable);
            assertFalse(checks.blocked(Network.LINKEDIN), unreachable);
            assertFalse(checks.blocked(Network.YOUTUBE), unreachable);
        }
        when(media.baseUrl()).thenReturn("https://media.example.com");
        assertFalse(checks.blocked(Network.INSTAGRAM));
    }

    @Test
    void onlyAnAdministratorIsToldWhichSettingToChange() {
        when(config.publicBaseUrl()).thenReturn("http://ahem.example.com");

        assertTrue(checks.check(Network.X, true).getFirst().fix().contains("AHEM_PUBLIC_BASE_URL"));
        assertFalse(checks.check(Network.X, false).getFirst().fix().contains("AHEM_"));
    }
}
