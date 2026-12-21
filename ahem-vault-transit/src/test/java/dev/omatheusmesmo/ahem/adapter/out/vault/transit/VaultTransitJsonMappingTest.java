package dev.omatheusmesmo.ahem.adapter.out.vault.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.AppRoleLoginRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.AppRoleLoginResponse;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.DecryptResponse;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.DerivedEncryptRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.EncryptRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.EncryptResponse;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.KeyInfoResponse;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

/**
 * Verifies the {@code jjq} JSON wire format of Vault Transit HTTP API payloads.
 */
class VaultTransitJsonMappingTest {

    private final JqMapper mapper = JqMapper.create();

    @Test
    void encryptRequestUsesAssociatedDataWithoutNullContext() {
        String json = mapper.toJson(new EncryptRequest("cGxhaW4=", "YWFk"));

        assertTrue(json.contains("\"plaintext\":\"cGxhaW4=\""));
        assertTrue(json.contains("\"associated_data\":\"YWFk\""));
        assertFalse(json.contains("context"));
    }

    @Test
    void derivedEncryptRequestIncludesContextAndAssociatedData() {
        String json = mapper.toJson(new DerivedEncryptRequest("cGxhaW4=", "YWFk", "YWFk"));

        assertTrue(json.contains("\"context\":\"YWFk\""));
        assertTrue(json.contains("\"associated_data\":\"YWFk\""));
    }

    @Test
    void parsesVaultTransitResponses() {
        EncryptResponse enc = mapper.fromJson(
                "{\"data\":{\"ciphertext\":\"vault:v3:abc\",\"key_version\":3}}", EncryptResponse.class);
        assertEquals("vault:v3:abc", enc.data().ciphertext());
        assertEquals(3, enc.data().keyVersion());

        DecryptResponse dec = mapper.fromJson(
                "{\"data\":{\"plaintext\":\"c2VjcmV0\"}}", DecryptResponse.class);
        assertEquals("c2VjcmV0", dec.data().plaintext());

        KeyInfoResponse info = mapper.fromJson(
                "{\"data\":{\"latest_version\":4}}", KeyInfoResponse.class);
        assertEquals(4, info.data().latestVersion());

        String loginReq = mapper.toJson(new AppRoleLoginRequest("r1", "s1"));
        assertTrue(loginReq.contains("\"role_id\":\"r1\""));
        assertTrue(loginReq.contains("\"secret_id\":\"s1\""));

        AppRoleLoginResponse login = mapper.fromJson(
                "{\"auth\":{\"client_token\":\"hvs.xyz\",\"lease_duration\":3600}}", AppRoleLoginResponse.class);
        assertEquals("hvs.xyz", login.auth().clientToken());
        assertEquals(3600L, login.auth().leaseDuration());
    }
}
