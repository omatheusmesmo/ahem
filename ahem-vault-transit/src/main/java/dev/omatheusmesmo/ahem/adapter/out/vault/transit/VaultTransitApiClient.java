package dev.omatheusmesmo.ahem.adapter.out.vault.transit;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "vault-transit")
public interface VaultTransitApiClient {

    @POST
    @Path("/v1/{mount}/encrypt/{keyName}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    EncryptResponse encrypt(
            @PathParam("mount") String mount,
            @PathParam("keyName") String keyName,
            @HeaderParam("X-Vault-Token") String token,
            @HeaderParam("X-Vault-Namespace") String namespace,
            EncryptRequest request);

    @POST
    @Path("/v1/{mount}/encrypt/{keyName}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    EncryptResponse encryptDerived(
            @PathParam("mount") String mount,
            @PathParam("keyName") String keyName,
            @HeaderParam("X-Vault-Token") String token,
            @HeaderParam("X-Vault-Namespace") String namespace,
            DerivedEncryptRequest request);

    @POST
    @Path("/v1/{mount}/decrypt/{keyName}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    DecryptResponse decrypt(
            @PathParam("mount") String mount,
            @PathParam("keyName") String keyName,
            @HeaderParam("X-Vault-Token") String token,
            @HeaderParam("X-Vault-Namespace") String namespace,
            DecryptRequest request);

    @POST
    @Path("/v1/{mount}/decrypt/{keyName}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    DecryptResponse decryptDerived(
            @PathParam("mount") String mount,
            @PathParam("keyName") String keyName,
            @HeaderParam("X-Vault-Token") String token,
            @HeaderParam("X-Vault-Namespace") String namespace,
            DerivedDecryptRequest request);

    @POST
    @Path("/v1/{mount}/keys/{keyName}/rotate")
    @Produces(MediaType.APPLICATION_JSON)
    RestResponse<Void> rotateKey(
            @PathParam("mount") String mount,
            @PathParam("keyName") String keyName,
            @HeaderParam("X-Vault-Token") String token,
            @HeaderParam("X-Vault-Namespace") String namespace);

    @GET
    @Path("/v1/{mount}/keys/{keyName}")
    @Produces(MediaType.APPLICATION_JSON)
    KeyInfoResponse readKey(
            @PathParam("mount") String mount,
            @PathParam("keyName") String keyName,
            @HeaderParam("X-Vault-Token") String token,
            @HeaderParam("X-Vault-Namespace") String namespace);

    @POST
    @Path("/v1/auth/{authMount}/login")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    AppRoleLoginResponse loginAppRole(
            @PathParam("authMount") String authMount,
            @HeaderParam("X-Vault-Namespace") String namespace,
            AppRoleLoginRequest request);

    @GET
    @Path("/v1/sys/health")
    @Produces(MediaType.APPLICATION_JSON)
    RestResponse<String> sysHealth();

    @JqMapped
    record EncryptRequest(
            String plaintext,
            @JqName("associated_data") String associatedData) {
    }

    @JqMapped
    record DerivedEncryptRequest(
            String plaintext,
            String context,
            @JqName("associated_data") String associatedData) {
    }

    @JqMapped
    record EncryptResponse(EncryptData data) {
    }

    @JqMapped
    record EncryptData(
            String ciphertext,
            @JqName("key_version") Integer keyVersion) {
    }

    @JqMapped
    record DecryptRequest(
            String ciphertext,
            @JqName("associated_data") String associatedData) {
    }

    @JqMapped
    record DerivedDecryptRequest(
            String ciphertext,
            String context,
            @JqName("associated_data") String associatedData) {
    }

    @JqMapped
    record DecryptResponse(DecryptData data) {
    }

    @JqMapped
    record DecryptData(String plaintext) {
    }

    @JqMapped
    record KeyInfoResponse(KeyInfoData data) {
    }

    @JqMapped
    record KeyInfoData(@JqName("latest_version") Integer latestVersion) {
    }

    @JqMapped
    record AppRoleLoginRequest(
            @JqName("role_id") String roleId,
            @JqName("secret_id") String secretId) {
    }

    @JqMapped
    record AppRoleLoginResponse(AppRoleAuth auth) {
    }

    @JqMapped
    record AppRoleAuth(
            @JqName("client_token") String clientToken,
            @JqName("lease_duration") Long leaseDuration) {
    }
}
