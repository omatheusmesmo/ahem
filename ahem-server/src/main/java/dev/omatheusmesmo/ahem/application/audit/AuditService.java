package dev.omatheusmesmo.ahem.application.audit;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.ActingUser;
import dev.omatheusmesmo.ahem.application.port.AuditEventRepository;
import dev.omatheusmesmo.ahem.application.task.AgendaLanguage;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.domain.AuditedAccount;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Append-only security audit log service. {@code record} uses {@code REQUIRES_NEW} so rejected
 * attempts are recorded even when an outer transaction rolls back. Rows are removed only by the
 * retention cleanup.
 */
@ApplicationScoped
public class AuditService {

    private static final int MAX_ACTOR = 128;
    private static final int MAX_ACTOR_TYPE = 32;
    private static final int MAX_ACTION = 64;
    private static final int MAX_TARGET = 256;
    private static final int MAX_OUTCOME = 32;
    private static final int MAX_CLIENT_ADDRESS = 128;

    private final AuditEventRepository repository;
    private final Clock clock;
    private final Event<AuditEvent> recorded;

    private final ActingUser actingUser;

    public AuditService(AuditEventRepository repository, Clock clock, Event<AuditEvent> recorded,
            ActingUser actingUser) {
        this.actingUser = actingUser;
        this.repository = repository;
        this.clock = clock;
        this.recorded = recorded;
    }

    /**
     * Records an event of the user the current request acts for.
     */
    @Transactional(TxType.REQUIRES_NEW)
    public AuditEvent record(
            String actor,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress) {
        return append(acting(), actor, actorType, action, target, outcome, clientAddress);
    }

    /**
     * Records an event about a connected account. The stored target is the account id followed by the name of its
     * network. The handle and display name go to the security alert only.
     */
    @Transactional(TxType.REQUIRES_NEW)
    public AuditEvent recordAccount(
            String actor,
            String actorType,
            String action,
            SocialAccount account,
            String outcome,
            String clientAddress) {
        String target = account.id() + " " + AgendaLanguage.EN.networkLabel(account.network());
        return append(acting(), actor, actorType, action, target, outcome, clientAddress, AuditedAccount.of(account));
    }

    /**
     * Records an event of a user the request is not authenticated as, for example while signing in.
     *
     * @param actorUserId the user, or {@code null} when no account matched
     */
    @Transactional(TxType.REQUIRES_NEW)
    public AuditEvent recordFor(
            UUID actorUserId,
            String actor,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress) {
        return append(actorUserId, actor, actorType, action, target, outcome, clientAddress);
    }

    /**
     * Records an event that must commit or roll back together with the change it describes.
     */
    @Transactional(TxType.MANDATORY)
    public AuditEvent recordInCurrentTransaction(
            String actor,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress) {
        return append(acting(), actor, actorType, action, target, outcome, clientAddress);
    }

    /**
     * Like {@link #recordInCurrentTransaction(String, String, String, String, String, String)}, for a user the
     * request is not authenticated as.
     */
    @Transactional(TxType.MANDATORY)
    public AuditEvent recordInCurrentTransactionFor(
            UUID actorUserId,
            String actor,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress) {
        return append(actorUserId, actor, actorType, action, target, outcome, clientAddress);
    }

    private UUID acting() {
        return actingUser.userId().orElse(null);
    }

    private AuditEvent append(
            UUID actorUserId,
            String actor,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress) {
        return append(actorUserId, actor, actorType, action, target, outcome, clientAddress, null);
    }

    private AuditEvent append(
            UUID actorUserId,
            String actor,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress,
            AuditedAccount account) {
        AuditEvent event = new AuditEvent(
                UUID.randomUUID(),
                clock.instant(),
                truncate(defaultIfBlank(actor, "anonymous"), MAX_ACTOR),
                truncate(defaultIfBlank(actorType, "anonymous"), MAX_ACTOR_TYPE),
                truncate(defaultIfBlank(action, "UNKNOWN"), MAX_ACTION),
                target == null || target.isBlank() ? null : truncate(target.strip(), MAX_TARGET),
                truncate(defaultIfBlank(outcome, "UNKNOWN"), MAX_OUTCOME),
                clientAddress == null || clientAddress.isBlank() ? null
                        : truncate(clientAddress.strip(), MAX_CLIENT_ADDRESS),
                actorUserId,
                account);
        recorded.fire(event);
        return repository.save(event);
    }

    @Transactional
    public List<AuditEvent> list(PageRequest page) {
        return repository.findAll(page);
    }

    private static String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.strip();
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
