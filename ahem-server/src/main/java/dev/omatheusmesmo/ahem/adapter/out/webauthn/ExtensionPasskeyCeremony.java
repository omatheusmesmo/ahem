package dev.omatheusmesmo.ahem.adapter.out.webauthn;

import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import com.webauthn4j.data.AuthenticatorTransport;
import com.webauthn4j.data.PublicKeyCredentialCreationOptions;
import com.webauthn4j.data.PublicKeyCredentialDescriptor;
import com.webauthn4j.data.PublicKeyCredentialRequestOptions;
import com.webauthn4j.data.PublicKeyCredentialType;
import com.webauthn4j.data.PublicKeyCredentialUserEntity;
import com.webauthn4j.data.client.challenge.Challenge;
import com.webauthn4j.util.exception.WebAuthnException;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.port.PasskeyCeremony;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistration;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.security.webauthn.WebAuthnLoginResponse;
import io.quarkus.security.webauthn.WebAuthnRegisterResponse;
import io.quarkus.security.webauthn.WebAuthnSecurity;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

/**
 * The programmatic API of the Quarkus WebAuthn extension, which keeps the challenge in an encrypted cookie of the
 * request. The only place of Ahem, with the user provider, that sees its types or a Vert.x one (ADR 0007).
 */
@ApplicationScoped
public class ExtensionPasskeyCeremony implements PasskeyCeremony {

    private static final Logger LOG = Logger.getLogger(ExtensionPasskeyCeremony.class);
    private static final String CHALLENGE_COOKIE = "_quarkus_webauthn_challenge";

    private final WebAuthnSecurity webAuthn;
    private final RoutingContext request;
    private final JqMapper mapper;

    public ExtensionPasskeyCeremony(WebAuthnSecurity webAuthn, RoutingContext request, JqMapper mapper) {
        this.webAuthn = webAuthn;
        this.request = request;
        this.mapper = mapper;
    }

    @Override
    public PasskeyOptions registrationOptions(UUID userId, String accountName, List<Passkey> registered) {
        String userName = userId.toString();
        PublicKeyCredentialCreationOptions options = webAuthn.getRegisterChallenge(userName, userName, request)
                .await().indefinitely();
        return new PasskeyOptions(webAuthn.toJsonString(forAccount(options, userId, accountName, registered)),
                base64Url(options.getChallenge()));
    }

    /**
     * The extension sends a random user handle, its own user name and an empty exclude list, so that an anonymous
     * caller learns nothing (quarkusio/quarkus#44292). Ahem builds options only for a signed-in user (ADR 0007).
     */
    private static PublicKeyCredentialCreationOptions forAccount(PublicKeyCredentialCreationOptions options,
            UUID userId, String accountName, List<Passkey> registered) {
        return new PublicKeyCredentialCreationOptions(options.getRp(),
                new PublicKeyCredentialUserEntity(Passkey.userHandle(userId), accountName, accountName),
                options.getChallenge(), options.getPubKeyCredParams(), options.getTimeout(),
                registered.stream().map(ExtensionPasskeyCeremony::descriptor).toList(),
                options.getAuthenticatorSelection(), options.getAttestation(), options.getExtensions());
    }

    private static PublicKeyCredentialDescriptor descriptor(Passkey passkey) {
        return new PublicKeyCredentialDescriptor(PublicKeyCredentialType.PUBLIC_KEY,
                Base64.getUrlDecoder().decode(passkey.credential().credentialId()),
                passkey.transports()
                        .stream()
                        .map(transport -> AuthenticatorTransport.create(transport.wireName()))
                        .collect(Collectors.toSet()));
    }

    @Override
    public PasskeyOptions assertionOptions(UUID userId, List<Passkey> registered) {
        PublicKeyCredentialRequestOptions options = webAuthn.getLoginChallenge(userId.toString(), request)
                .await().indefinitely();
        return new PasskeyOptions(webAuthn.toJsonString(allowing(options, registered)),
                base64Url(options.getChallenge()));
    }

    /** The extension sends an empty allow list, with which a browser offers any passkey of this host. */
    private static PublicKeyCredentialRequestOptions allowing(PublicKeyCredentialRequestOptions options,
            List<Passkey> registered) {
        return new PublicKeyCredentialRequestOptions(options.getChallenge(), options.getTimeout(), options.getRpId(),
                registered.stream().map(ExtensionPasskeyCeremony::descriptor).toList(),
                options.getUserVerification(), options.getExtensions());
    }

    @Override
    public void discardChallenge() {
        request.response().addCookie(Cookie.cookie(CHALLENGE_COOKIE, "").setPath("/").setMaxAge(0));
    }

    @Override
    public String challengeOf(String clientDataJson) {
        try {
            ClientData clientData = mapper.fromJson(Base64.getUrlDecoder().decode(clientDataJson), ClientData.class);
            if (clientData == null || clientData.challenge() == null) {
                throw new DomainException("The passkey answer was refused");
            }
            return clientData.challenge();
        } catch (RuntimeException e) {
            throw refused(e);
        }
    }

    @Override
    public PasskeyRegistration verifyRegistration(UUID userId, PasskeyRegistrationAnswer answer) {
        requireChallengeCookie();
        WebAuthnRegisterResponse response = new WebAuthnRegisterResponse();
        response.webAuthnId = answer.id();
        response.webAuthnRawId = answer.rawId();
        response.webAuthnType = answer.type();
        response.webAuthnResponseClientDataJSON = answer.clientDataJson();
        response.webAuthnResponseAttestationObject = answer.attestationObject();
        return verified(webAuthn.register(userId.toString(), response, request)
                .map(registered -> new PasskeyRegistration(PasskeyRecords.toDomain(registered),
                        registered.getClientData().getOrigin().getHost())));
    }

    @Override
    public PasskeyCredential verifyAssertion(PasskeyAssertionAnswer answer) {
        requireChallengeCookie();
        WebAuthnLoginResponse response = new WebAuthnLoginResponse();
        response.webAuthnId = answer.id();
        response.webAuthnRawId = answer.rawId();
        response.webAuthnType = answer.type();
        response.webAuthnResponseClientDataJSON = answer.clientDataJson();
        response.webAuthnResponseAuthenticatorData = answer.authenticatorData();
        response.webAuthnResponseSignature = answer.signature();
        response.webAuthnResponseUserHandle = answer.userHandle();
        return verified(webAuthn.login(response, request)
                .map(PasskeyRecords::toDomain));
    }

    private void requireChallengeCookie() {
        if (request.request().getCookie(CHALLENGE_COOKIE) == null) {
            throw new DomainException("The passkey answer was refused");
        }
    }

    private static <T> T verified(Uni<T> verification) {
        try {
            return verification.await().indefinitely();
        } catch (WebAuthnException | IllegalArgumentException e) {
            throw refused(e);
        } catch (RuntimeException e) {
            if (e.getClass() != RuntimeException.class) {
                throw e;
            }
            throw refused(e);
        }
    }

    private static DomainException refused(RuntimeException cause) {
        LogFields.event("passkey.refused")
                .and(LogField.REASON,
                        cause.getClass().getSimpleName() + ": " + LogText.freeText(cause.getMessage()))
                .log(LOG, Level.INFO, "A passkey answer was refused");
        return new DomainException("The passkey answer was refused");
    }

    private static String base64Url(Challenge challenge) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(challenge.getValue());
    }

    @JqMapped
    record ClientData(@JqName("challenge") String challenge) {
    }
}
