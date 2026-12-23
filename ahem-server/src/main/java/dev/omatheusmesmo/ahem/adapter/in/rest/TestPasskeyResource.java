package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.security.PasskeyService;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.arc.properties.IfBuildProperty;

/**
 * Test-only way into the passkey ceremonies, so that the integration tests run them in the packaged and native
 * application (#324). Compiled out of production builds unless {@code ahem.test.passkey-probe.enabled=true} is set
 * at build time.
 */
@Path("/api/v1/test/passkeys")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.INSTANCE_ADMIN)
@IfBuildProperty(name = "ahem.test.passkey-probe.enabled", stringValue = "true")
public class TestPasskeyResource {

    private static final int SHORT = 1024;
    private static final int LONG = 16 * 1024;

    private final PasskeyService passkeys;
    private final CurrentActor actor;

    public TestPasskeyResource(PasskeyService passkeys, CurrentActor actor) {
        this.passkeys = passkeys;
        this.actor = actor;
    }

    @POST
    @Path("/registration/options")
    public String registrationOptions() {
        return passkeys.registrationOptions(userName());
    }

    @POST
    @Path("/registration")
    public PasskeyResponse register(@Valid @NotNull RegistrationRequest request) {
        return PasskeyResponse.of(passkeys.register(userName(), new PasskeyRegistrationAnswer(request.id(),
                request.rawId(), request.type(), request.clientDataJson(), request.attestationObject())));
    }

    @POST
    @Path("/assertion/options")
    public String assertionOptions() {
        return passkeys.assertionOptions(userName());
    }

    @POST
    @Path("/assertion")
    public PasskeyResponse verify(@Valid @NotNull AssertionRequest request) {
        return PasskeyResponse.of(passkeys.verify(userName(), new PasskeyAssertionAnswer(request.id(),
                request.rawId(), request.type(), request.clientDataJson(), request.authenticatorData(),
                request.signature(), request.userHandle())));
    }

    private String userName() {
        return actor.userId().toString();
    }

    @JqMapped
    public record RegistrationRequest(
            @JqName("id") @NotBlank @Size(max = SHORT) String id,
            @JqName("rawId") @NotBlank @Size(max = SHORT) String rawId,
            @JqName("type") @NotBlank @Size(max = SHORT) String type,
            @JqName("clientDataJSON") @NotBlank @Size(max = LONG) String clientDataJson,
            @JqName("attestationObject") @NotBlank @Size(max = LONG) String attestationObject) {
    }

    @JqMapped
    public record AssertionRequest(
            @JqName("id") @NotBlank @Size(max = SHORT) String id,
            @JqName("rawId") @NotBlank @Size(max = SHORT) String rawId,
            @JqName("type") @NotBlank @Size(max = SHORT) String type,
            @JqName("clientDataJSON") @NotBlank @Size(max = LONG) String clientDataJson,
            @JqName("authenticatorData") @NotBlank @Size(max = LONG) String authenticatorData,
            @JqName("signature") @NotBlank @Size(max = SHORT) String signature,
            @JqName("userHandle") @Size(max = SHORT) String userHandle) {
    }

    @JqMapped
    public record PasskeyResponse(
            @JqName("credentialId") String credentialId,
            @JqName("counter") long counter) {

        static PasskeyResponse of(PasskeyCredential credential) {
            return new PasskeyResponse(credential.credentialId(), credential.counter());
        }
    }
}
