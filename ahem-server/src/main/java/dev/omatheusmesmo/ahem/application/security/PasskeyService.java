package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.PasskeyCeremony;
import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistration;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyTransport;
import io.quarkus.narayana.jta.QuarkusTransaction;

/**
 * Registers, lists, removes and verifies passkeys, doing what the WebAuthn extension leaves to the application:
 * single use of the challenge, ownership, user handle and counter. A verified assertion signs nobody in here.
 * It also turns passkey only on and off, because that depends on which passkeys the user has.
 */
@ApplicationScoped
public class PasskeyService {

    private static final Duration CHALLENGE_LIFETIME = Duration.ofMinutes(5);

    private final PasskeyCeremony ceremony;
    private final PasskeyRepository passkeys;
    private final Clock clock;
    private final PasskeyOrigin origin;
    private final AppUserRepository users;
    private final AuditService audit;
    private final RecoveryCodeRepository recoveryCodes;
    private final OwnerScope ownerScope;

    public PasskeyService(PasskeyCeremony ceremony, PasskeyRepository passkeys, Clock clock, PasskeyOrigin origin,
            AppUserRepository users, AuditService audit, RecoveryCodeRepository recoveryCodes, OwnerScope ownerScope) {
        this.recoveryCodes = recoveryCodes;
        this.ownerScope = ownerScope;
        this.users = users;
        this.audit = audit;
        this.ceremony = ceremony;
        this.passkeys = passkeys;
        this.clock = clock;
        this.origin = origin;
    }

    public String registrationOptions(UUID userId) {
        origin.require();
        AppUser user = users.findById(userId).orElseThrow(() -> unknownUser(userId));
        List<Passkey> registered = passkeys.findByUserId(userId);
        requireRoom(registered);
        return record(ceremony.registrationOptions(userId, user.username(), registered), userId,
                PasskeyCeremonyType.REGISTRATION);
    }

    /**
     * @throws DomainException when the user has no passkey that works on the configured origin
     */
    public String assertionOptions(UUID userId) {
        return ownerScope.actingAs(userId, () -> offer(userId));
    }

    private String offer(UUID userId) {
        origin.require();
        List<Passkey> usable = usable(userId);
        if (usable.isEmpty()) {
            throw new DomainException("No passkey of this account works on this address");
        }
        return record(ceremony.assertionOptions(userId, usable), userId, PasskeyCeremonyType.ASSERTION);
    }

    /** Whether passkeys are on and the user has one registered on the host name of the origin. */
    public boolean isAvailableTo(UUID userId) {
        return ownerScope.actingAs(userId, () -> !usable(userId).isEmpty());
    }

    /**
     * Stores a new passkey. Like a removal, it signs out the other web sessions of the user, so the caller keeps
     * its own with the returned session version.
     */
    public Registered register(UUID userId, String label, PasskeyRegistrationAnswer answer, Requester requester) {
        origin.require();
        String name = Passkey.checkedLabel(label);
        consume(answer.clientDataJson(), userId, PasskeyCeremonyType.REGISTRATION);
        PasskeyRegistration registration = ceremony.verifyRegistration(userId, answer);
        Passkey passkey = new Passkey(UUID.randomUUID(), registration.credential(), name,
                registration.relyingPartyId(), transports(answer), clock.instant(), null);
        return QuarkusTransaction.requiringNew().call(() -> {
            AppUser user = users.lockForUpdate(userId).orElseThrow(() -> unknownUser(userId));
            requireRoom(passkeys.findByUserId(userId));
            if (!passkeys.save(passkey)) {
                throw new DomainException("This passkey is already registered");
            }
            return new Registered(passkey,
                    recordChange(user, "PASSKEY_REGISTERED", passkey.id().toString(), requester));
        });
    }

    /**
     * Removes a passkey of the user and returns the new session version. It needs no ceremony, so it works also
     * while passkeys are off.
     *
     * @throws ResourceNotFoundException when the user has no such passkey, also when it belongs to somebody else
     * @throws DomainException when passkey only is on and this is the last passkey that works on this address
     */
    public int remove(UUID userId, UUID passkeyId, Requester requester) {
        return QuarkusTransaction.requiringNew().call(() -> {
            AppUser user = users.lockForUpdate(userId).orElseThrow(() -> unknownUser(userId));
            boolean wasUsable = usable(userId).stream().anyMatch(passkey -> passkey.id().equals(passkeyId));
            if (!passkeys.delete(userId, passkeyId)) {
                throw new ResourceNotFoundException("There is no passkey " + passkeyId);
            }
            if (wasUsable && users.isPasskeyOnly(userId) && usable(userId).isEmpty()) {
                throw new DomainException("Turn passkey only off before you remove your last passkey");
            }
            return recordChange(user, "PASSKEY_REMOVED", passkeyId.toString(), requester);
        });
    }

    public boolean isPasskeyOnly(UUID userId) {
        return ownerScope.actingAs(userId, () -> users.isPasskeyOnly(userId));
    }

    public int unusedRecoveryCodes(UUID userId) {
        return recoveryCodes.findUnusedByUserId(userId).size();
    }

    /**
     * From now on no TOTP code of the user is accepted, at sign-in or step-up. It signs out their other web
     * sessions and returns the new session version.
     *
     * @throws DomainException when the user could not get back in: no enrolled TOTP, no passkey that works on
     *         this address, or no recovery code left
     */
    public int enablePasskeyOnly(UUID userId, Requester requester) {
        origin.require();
        return QuarkusTransaction.requiringNew().call(() -> {
            AppUser user = users.lockForUpdate(userId).orElseThrow(() -> unknownUser(userId));
            if (users.isPasskeyOnly(userId)) {
                return user.sessionVersion();
            }
            if (!user.totpEnabled() || usable(userId).isEmpty() || unusedRecoveryCodes(userId) == 0) {
                throw new DomainException("Passkey only needs a passkey for this address and an unused recovery code");
            }
            users.setPasskeyOnly(userId, true);
            return recordChange(user, "PASSKEY_ONLY_ENABLED", userId.toString(), requester);
        });
    }

    /**
     * Accepts TOTP codes again. It needs no passkey, so it works also while passkeys are off.
     */
    public int disablePasskeyOnly(UUID userId, Requester requester) {
        return QuarkusTransaction.requiringNew().call(() -> {
            AppUser user = users.lockForUpdate(userId).orElseThrow(() -> unknownUser(userId));
            if (!users.isPasskeyOnly(userId)) {
                return user.sessionVersion();
            }
            users.setPasskeyOnly(userId, false);
            return recordChange(user, "PASSKEY_ONLY_DISABLED", userId.toString(), requester);
        });
    }

    /** Oldest first. */
    public List<Passkey> list(UUID userId) {
        return passkeys.findByUserId(userId);
    }

    public PasskeyCredential verify(UUID userId, PasskeyAssertionAnswer answer) {
        origin.require();
        consume(answer.clientDataJson(), userId, PasskeyCeremonyType.ASSERTION);
        PasskeyCredential credential = ceremony.verifyAssertion(answer);
        if (!credential.userId().equals(userId)
                || !namesNobodyElse(answer.userHandle(), userId)
                || !passkeys.recordUse(userId, credential.credentialId(), credential.counter(), clock.instant())) {
            throw new DomainException("The passkey answer was refused");
        }
        return credential;
    }

    private List<Passkey> usable(UUID userId) {
        Optional<String> host = origin.relyingPartyId();
        return host.map(current -> passkeys.findByUserId(userId)
                .stream()
                .filter(passkey -> passkey.relyingPartyId().equals(current))
                .toList()).orElseGet(List::of);
    }

    /** An authenticator may leave the user handle out. When it sends one, it is the one of the user (WebAuthn 7.2). */
    private static boolean namesNobodyElse(String userHandle, UUID userId) {
        if (userHandle == null || userHandle.isEmpty()) {
            return true;
        }
        try {
            return Arrays.equals(Base64.getUrlDecoder().decode(userHandle), Passkey.userHandle(userId));
        } catch (IllegalArgumentException notBase64) {
            return false;
        }
    }

    private int recordChange(AppUser user, String action, String target, Requester requester) {
        AppUser updated = users.save(user.withIncrementedSessionVersion(clock.instant()));
        audit.recordInCurrentTransactionFor(user.id(), requester.actor(), requester.actorType(), action,
                target, "SUCCESS", requester.clientAddress());
        return updated.sessionVersion();
    }

    private static void requireRoom(List<Passkey> registered) {
        if (registered.size() >= PasskeyRepository.MAX_PER_USER) {
            throw new DomainException(
                    "No more than " + PasskeyRepository.MAX_PER_USER + " passkeys can be registered");
        }
    }

    private static ResourceNotFoundException unknownUser(UUID userId) {
        return new ResourceNotFoundException("There is no user " + userId);
    }

    private static Set<PasskeyTransport> transports(PasskeyRegistrationAnswer answer) {
        return answer.transports()
                .stream()
                .flatMap(name -> PasskeyTransport.fromWireName(name).stream())
                .collect(Collectors.toSet());
    }

    private String record(PasskeyOptions options, UUID userId, PasskeyCeremonyType type) {
        if (!passkeys.recordChallenge(options.challenge(), userId, type,
                clock.instant().plus(CHALLENGE_LIFETIME))) {
            ceremony.discardChallenge();
            throw new DomainException("The passkey ceremony has to start again");
        }
        return options.json();
    }

    private void consume(String clientDataJson, UUID userId, PasskeyCeremonyType type) {
        if (!passkeys.consumeChallenge(ceremony.challengeOf(clientDataJson), userId, type, clock.instant())) {
            throw new DomainException("The passkey answer was refused");
        }
    }

    /** Who asked for a change, for the audit log. */
    public record Requester(String actor, String actorType, String clientAddress) {
    }

    public record Registered(Passkey passkey, int sessionVersion) {
    }
}
