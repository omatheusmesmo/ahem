package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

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

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.security.PasskeyService;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyTransport;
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

    private final AuditActorResolver actorResolver;

    public TestPasskeyResource(PasskeyService passkeys, CurrentActor actor, AuditActorResolver actorResolver) {
        this.actorResolver = actorResolver;
        this.passkeys = passkeys;
        this.actor = actor;
    }

    @POST
    @Path("/registration/options")
    public String registrationOptions() {
        return passkeys.registrationOptions(actor.userId());
    }

    @POST
    @Path("/registration")
    public RegisteredResponse register(@Valid @NotNull RegistrationRequest request) {
        AuditActorResolver.ActorInfo requester = actorResolver.current();
        return RegisteredResponse.of(passkeys.register(actor.userId(), request.label(),
                new PasskeyRegistrationAnswer(request.id(), request.rawId(), request.type(), request.clientDataJson(),
                        request.attestationObject(), request.transports()),
                new PasskeyService.Requester(requester.actor(), requester.actorType(), requester.clientAddress()))
                .passkey());
    }

    @POST
    @Path("/assertion/options")
    public String assertionOptions() {
        return passkeys.assertionOptions(actor.userId());
    }

    @POST
    @Path("/assertion")
    public PasskeyResponse verify(@Valid @NotNull AssertionRequest request) {
        return PasskeyResponse.of(passkeys.verify(actor.userId(), new PasskeyAssertionAnswer(request.id(),
                request.rawId(), request.type(), request.clientDataJson(), request.authenticatorData(),
                request.signature(), request.userHandle())));
    }

    @JqMapped
    public record RegistrationRequest(
            @JqName("id") @NotBlank @Size(max = SHORT) String id,
            @JqName("rawId") @NotBlank @Size(max = SHORT) String rawId,
            @JqName("type") @NotBlank @Size(max = SHORT) String type,
            @JqName("clientDataJSON") @NotBlank @Size(max = LONG) String clientDataJson,
            @JqName("attestationObject") @NotBlank @Size(max = LONG) String attestationObject,
            @JqName("transports") @Size(max = 16) List<@NotBlank @Size(max = 32) String> transports,
            @JqName("label") @NotBlank @Size(max = SHORT) String label) {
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
    public record RegisteredResponse(
            @JqName("credentialId") String credentialId,
            @JqName("label") String label,
            @JqName("relyingPartyId") String relyingPartyId,
            @JqName("transports") List<String> transports) {

        static RegisteredResponse of(Passkey passkey) {
            return new RegisteredResponse(passkey.credential().credentialId(), passkey.label(),
                    passkey.relyingPartyId(),
                    passkey.transports().stream().sorted().map(PasskeyTransport::wireName).toList());
        }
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
