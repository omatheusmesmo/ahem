package dev.omatheusmesmo.ahem.application.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.AuditEventRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.security.FailureWindowLimiter;
import dev.omatheusmesmo.ahem.application.task.AgendaLanguage;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.runtime.StartupEvent;

/**
 * Sends security alerts for audit events to the notify webhook, after the audit transaction commits. The request that
 * caused the event only queues the alert: one virtual thread delivers from a bounded queue, and an alert that does
 * not fit is dropped, logged and counted in {@code droppedAlerts} of the alerts that follow.
 * <p>
 * Repeated failed sign-ins are counted over all accounts and addresses, so that spreading the attempts does not avoid
 * the alert. It fires once per window, as does the locked account alert for one account.
 */
@ApplicationScoped
public class SecurityAlertNotifier {

    public static final String EVENT_NAME = "security.alert";

    private static final String ACCOUNT_LOCKED = "LOGIN_LOCKED";
    private static final String REPEATED_FAILURES = "REPEATED_LOGIN_FAILURES";
    private static final String NEW_ADDRESS = "LOGIN_NEW_ADDRESS";
    private static final String RECOVERY_CODE_USED = "RECOVERY_CODE_USED";
    private static final String SIGN_IN_SUCCESS = "LOGIN_SUCCESS";
    private static final String STEP_UP_SUCCESS = "STEP_UP_VERIFIED";
    private static final String STEP_UP_NEW_ADDRESS = "STEP_UP_NEW_ADDRESS";
    private static final Set<String> PUBLICATION_ACTIONS = Set.of("PUBLICATION_APPROVED", "PUBLICATION_APPROVED_DUE",
            "PUBLICATION_PUBLISH_NOW", "PUBLICATION_RETRIED");
    private static final Set<String> ACCOUNT_ACTIONS = Set.of("ACCOUNT_CONNECTED", "ACCOUNT_DISCONNECTED");
    private static final String PROXY_MISMATCH = "LOGIN_PROXY_MISMATCH";
    private static final String KIT_IMPORTED = "KIT_IMPORTED";
    private static final Set<String> FAILED_SIGN_INS = Set.of("LOGIN_FAILED", "LOGIN_TOTP_FAILED", ACCOUNT_LOCKED,
            PROXY_MISMATCH);
    private static final Set<String> KNOWN_NAMES = Set.of(ACCOUNT_LOCKED, REPEATED_FAILURES, NEW_ADDRESS,
            RECOVERY_CODE_USED, SIGN_IN_SUCCESS, PROXY_MISMATCH, "LOGIN_FAILED", "LOGIN_TOTP_FAILED", "LOGOUT", "RATE_LIMITED",
            "STEP_UP_VERIFIED", "STEP_UP_FAILED", "TOTP_ENROLMENT_STARTED", "TOTP_ENROLMENT_FAILED", "TOTP_ENROLLED",
            "TOTP_REPLACED", "PASSKEY_REGISTERED", "PASSKEY_REMOVED", "PASSKEY_ONLY_ENABLED", "PASSKEY_ONLY_DISABLED",
            "SIGN_OUT_EVERYWHERE", "API_KEY_CREATED", "API_KEY_REVOKED", "OAUTH_APPROVER_GRANTED",
            "OAUTH_DEVICE_APPROVED", "OAUTH_DEVICE_DENIED",
            "ACCOUNT_CONNECT_STARTED", "ACCOUNT_CONNECTED", "ACCOUNT_DISCONNECTED", "VAULT_ROTATED", "VAULT_MIGRATED",
            "PUBLICATION_APPROVED", "PUBLICATION_BULK_APPROVED", "PUBLICATION_PUBLISH_NOW", "PUBLICATION_RETRIED",
            "RETENTION_PURGE", "LOCKDOWN_ENTERED", "LOCKDOWN_LIFTED", "USER_ROLE_CHANGED", "USER_DISABLED", "USER_ENABLED",
            "USER_DELETION_REQUESTED", "USER_DELETED",
            "INVITATION_CREATED", "INVITATION_ACCEPTED", "INVITATION_REVOKED", "PASSWORD_CHANGED",
            "PASSWORD_CHANGE_FAILED", "PUBLICATION_APPROVED_DUE", KIT_IMPORTED, STEP_UP_NEW_ADDRESS, "STORAGE_LOW",
            "STORAGE_RECOVERED");
    private static final Pattern NAME = Pattern.compile("[A-Z0-9_]{1,64}");
    private static final Pattern ADDRESS = Pattern.compile("[0-9A-Fa-f:.]{2,45}");
    private static final Pattern ID = Pattern
            .compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final int MAX_QUEUE_CAPACITY = 10_000;
    private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(2);
    private static final String AUDIT_PAGE = "/ui/audit";
    private static final String UNKNOWN_ALERT_TITLE = "Security alert";
    private static final String SYSTEM_ACTOR = "system";
    private static final Logger LOG = Logger.getLogger(SecurityAlertNotifier.class);

    private final OwnerScope ownerScope;

    private final NotifyConfig config;
    private final SignedWebhook webhook;
    private final ChatCards cards;
    private final AuditEventRepository events;
    private final AppUserRepository users;
    private final PublicationRepository publications;
    private final PostRepository posts;
    private final SocialAccountRepository accounts;
    private final FailureWindowLimiter windows;
    private final ThreadPoolExecutor delivery;
    private final AtomicLong dropped = new AtomicLong();

    public SecurityAlertNotifier(NotifyConfig config, SignedWebhook webhook, ChatCards cards, AuditEventRepository events,
            AppUserRepository users, PublicationRepository publications, PostRepository posts,
            SocialAccountRepository accounts, Clock clock, OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        validate(config.alerts());
        this.config = config;
        this.webhook = webhook;
        this.cards = cards;
        this.events = events;
        this.users = users;
        this.publications = publications;
        this.posts = posts;
        this.accounts = accounts;
        this.windows = new FailureWindowLimiter(clock);
        this.delivery = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(config.alerts().queueCapacity()),
                Thread.ofVirtual().name("ahem-security-alert-", 0).factory());
    }

    void onStartup(@Observes StartupEvent started) {
        config.alerts().actions().stream()
                .filter(name -> !KNOWN_NAMES.contains(name))
                .forEach(name -> LOG.warnf("ahem.notify.alerts.actions names %s, which no audit event is known to use",
                        name));
    }

    void onAuditCommitted(@Observes(during = TransactionPhase.AFTER_SUCCESS) AuditEvent event) {
        if (!config.alerts().enabled() || !webhook.isConfigured()) {
            return;
        }
        alertsFor(event).forEach(alert -> enqueue(alert, event));
    }

    private List<String> alertsFor(AuditEvent event) {
        Set<String> enabled = config.alerts().actions();
        String action = event.action();
        List<String> alerts = new ArrayList<>(2);
        if (enabled.contains(action) && (!ACCOUNT_LOCKED.equals(action) || firstLockInWindow(event.actor()))) {
            alerts.add(action);
        }
        if (enabled.contains(REPEATED_FAILURES) && FAILED_SIGN_INS.contains(action) && reachedFailureThreshold()) {
            alerts.add(REPEATED_FAILURES);
        }
        if (enabled.contains(RECOVERY_CODE_USED) && usedRecoveryCode(event.target())
                && (SIGN_IN_SUCCESS.equals(action) || STEP_UP_SUCCESS.equals(action))) {
            alerts.add(RECOVERY_CODE_USED);
        }
        if (enabled.contains(NEW_ADDRESS) && SIGN_IN_SUCCESS.equals(action) && event.clientAddress() != null) {
            alerts.add(NEW_ADDRESS);
        }
        if (enabled.contains(STEP_UP_NEW_ADDRESS) && STEP_UP_SUCCESS.equals(action) && event.clientAddress() != null) {
            alerts.add(STEP_UP_NEW_ADDRESS);
        }
        return alerts;
    }

    /**
     * A sign-in target can carry the proxy identity after the method.
     */
    private static boolean usedRecoveryCode(String target) {
        return target != null && (target.equals("recovery-code") || target.startsWith("recovery-code "));
    }

    private boolean firstLockInWindow(String actor) {
        return firstToReach(new FailureWindowLimiter.Key("account-locked", actor, null), 1);
    }

    private boolean reachedFailureThreshold() {
        return firstToReach(new FailureWindowLimiter.Key("failed-sign-ins", null, null),
                config.alerts().failedSignInThreshold());
    }

    private synchronized boolean firstToReach(FailureWindowLimiter.Key key, int threshold) {
        FailureWindowLimiter.Limit limit = new FailureWindowLimiter.Limit(threshold,
                config.alerts().failedSignInWindow());
        return !windows.isBlocked(key, limit) && windows.recordFailure(key, limit) >= limit.maxFailures();
    }

    private void enqueue(String alert, AuditEvent event) {
        try {
            delivery.execute(() -> deliver(alert, event));
        } catch (RejectedExecutionException full) {
            LOG.warnf("Security alert %s for audit event %s dropped, the queue is full (%d dropped since start)",
                    alert, event.id(), dropped.incrementAndGet());
        }
    }

    private void deliver(String alert, AuditEvent event) {
        try {
            if (NEW_ADDRESS.equals(alert) && signedInFromThereBefore(event)) {
                return;
            }
            if (STEP_UP_NEW_ADDRESS.equals(alert) && authenticatedFromThereBefore(event)) {
                return;
            }
            webhook.send(EVENT_NAME, payload(alert, event));
        } catch (RuntimeException failure) {
            LOG.warnf("Security alert %s for audit event %s not delivered: %s", alert, event.id(),
                    failure.getClass().getSimpleName());
        }
    }

    private boolean signedInFromThereBefore(AuditEvent event) {
        Instant since = event.at().minus(config.alerts().newAddressLookback());
        return events.hasSuccessfulSignIn(event.actor(), event.clientAddress(), since, event.at(), event.id());
    }

    private boolean authenticatedFromThereBefore(AuditEvent event) {
        if (event.actorUserId() == null) {
            return false;
        }
        Instant since = event.at().minus(config.alerts().newAddressLookback());
        return ownerScope.actingAs(event.actorUserId(), () -> events.hasSuccessfulAuthentication(event.actorUserId(),
                event.clientAddress(), since, event.at(), event.id()));
    }

    private SecurityAlertPayload payload(String alert, AuditEvent event) {
        String address = event.clientAddress();
        Optional<Publication> publication = operatorPublication(event);
        Optional<SocialAccount> account = operatorAccount(event);
        Optional<Network> network = publication.map(Publication::network)
                .or(() -> account.map(SocialAccount::network));
        String actor = event.exportedActor();
        String owner = ownerOf(event);
        String target = targetOf(event);
        String title = publication.map(found -> titleOf(found, event)).orElse(null);
        Optional<AlertNotice> notice = AlertNotice.of(alert);
        String text = textOf(alert, notice, event, account.map(SocialAccount::network).orElse(null));
        List<ChatAttachment> attachments = cards.card(
                notice.map(AlertNotice::severity).orElse(Severity.ATTENTION),
                notice.map(AlertNotice::title).orElse(UNKNOWN_ALERT_TITLE),
                AUDIT_PAGE,
                event.at(),
                ChatField.untrusted("Who", actor),
                Objects.equals(owner, actor) ? null : ChatField.untrusted("Owner", owner),
                ChatField.untrusted("Address", address),
                account.isPresent() ? null : ChatField.untrusted("Target", target),
                network.map(found -> ChatField.trusted("Network", AgendaLanguage.EN.networkLabel(found))).orElse(null),
                ChatField.untrusted("Publication", title),
                account.map(found -> ChatField.untrusted("Account", found.handle())).orElse(null));
        return new SecurityAlertPayload(
                EVENT_NAME,
                alert,
                text,
                event.id().toString(),
                event.action(),
                actor,
                event.actorType(),
                owner,
                target,
                publicationId(event),
                title,
                event.outcome(),
                address,
                event.at(),
                dropped.get(),
                attachments);
    }

    /**
     * Catalogue wording, a validated address and the label of a network, nothing else. An event of the server itself
     * has no address to name.
     */
    private static String textOf(String alert, Optional<AlertNotice> notice, AuditEvent event, Network network) {
        String address = event.clientAddress();
        String from = address != null && ADDRESS.matcher(address).matches() ? address : "an unknown address";
        if (notice.isEmpty()) {
            return "Ahem security alert: " + alert + " from " + from;
        }
        if (address == null && SYSTEM_ACTOR.equals(event.actorType())) {
            return notice.get().sentence();
        }
        return network == null
                ? notice.get().sentenceFrom(from)
                : notice.get().sentenceFrom(from, accountOn(network));
    }

    private static String accountOn(Network network) {
        String label = AgendaLanguage.EN.networkLabel(network);
        return switch (network) {
            case X, INSTAGRAM -> "An " + label + " account";
            case LINKEDIN, YOUTUBE -> "A " + label + " account";
        };
    }

    private static UUID publicationOf(AuditEvent event) {
        String target = event.target();
        if (target == null || !PUBLICATION_ACTIONS.contains(event.action()) || !ID.matcher(target).matches()) {
            return null;
        }
        return UUID.fromString(target);
    }

    private static String publicationId(AuditEvent event) {
        UUID id = publicationOf(event);
        return id == null ? null : id.toString();
    }

    /**
     * The webhook belongs to the operator, so the series slug another user imported does not reach it.
     */
    private String targetOf(AuditEvent event) {
        if (KIT_IMPORTED.equals(event.action()) && !belongsToOperator(event.actorUserId(), event)) {
            return null;
        }
        return event.target();
    }

    /**
     * Only a publication of an instance administrator: nobody else's content reaches the operator webhook.
     */
    private Optional<Publication> operatorPublication(AuditEvent event) {
        UUID id = publicationOf(event);
        if (id == null) {
            return Optional.empty();
        }
        try {
            return publications.findByIdAcrossOwners(id)
                    .filter(publication -> belongsToOperator(publication.ownerId(), event));
        } catch (RuntimeException unreadable) {
            warnUnreadable("the title", event, unreadable);
            return Optional.empty();
        }
    }

    /**
     * Only an account of an instance administrator: nobody else's handle reaches the operator webhook. A disconnected
     * account is deleted before its audit event is recorded, so it is not found here.
     */
    private Optional<SocialAccount> operatorAccount(AuditEvent event) {
        String target = event.target();
        if (target == null || !ACCOUNT_ACTIONS.contains(event.action()) || !ID.matcher(target).matches()) {
            return Optional.empty();
        }
        try {
            return accounts.findByIdAcrossOwners(UUID.fromString(target))
                    .filter(account -> belongsToOperator(account.ownerId(), event));
        } catch (RuntimeException unreadable) {
            warnUnreadable("the account", event, unreadable);
            return Optional.empty();
        }
    }

    private boolean belongsToOperator(UUID userId, AuditEvent event) {
        if (userId == null) {
            return false;
        }
        try {
            return ownerScope.actingAs(userId,
                    () -> users.findById(userId).filter(AppUser::isInstanceAdmin).isPresent());
        } catch (RuntimeException unreadable) {
            warnUnreadable("the content of its owner", event, unreadable);
            return false;
        }
    }

    private String titleOf(Publication publication, AuditEvent event) {
        if (publication.postId() == null) {
            return null;
        }
        try {
            return ownerScope.actingAs(publication.ownerId(),
                    () -> posts.findById(publication.ownerId(), publication.postId()).map(Post::title).orElse(null));
        } catch (RuntimeException unreadable) {
            warnUnreadable("the title", event, unreadable);
            return null;
        }
    }

    private static void warnUnreadable(String missing, AuditEvent event, RuntimeException unreadable) {
        LOG.warnf("Security alert for audit event %s is sent without %s: %s", event.id(), missing,
                unreadable.getClass().getSimpleName());
    }

    private String ownerOf(AuditEvent event) {
        if (!event.actsThroughNamedCredential() || event.actorUserId() == null) {
            return null;
        }
        try {
            return ownerScope.actingAs(event.actorUserId(),
                    () -> users.findById(event.actorUserId()).map(AppUser::username).orElse(null));
        } catch (RuntimeException unreadable) {
            LOG.warnf("Security alert for audit event %s is sent without the owner of the actor: %s", event.id(),
                    unreadable.getClass().getSimpleName());
            return null;
        }
    }

    @PreDestroy
    void close() {
        delivery.shutdown();
        try {
            if (!delivery.awaitTermination(SHUTDOWN_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
                delivery.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            delivery.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static void validate(NotifyConfig.Alerts alerts) {
        require(alerts.queueCapacity() >= 1 && alerts.queueCapacity() <= MAX_QUEUE_CAPACITY,
                "ahem.notify.alerts.queue-capacity must be between 1 and " + MAX_QUEUE_CAPACITY);
        require(alerts.failedSignInThreshold() >= 1, "ahem.notify.alerts.failed-sign-in-threshold must be at least 1");
        require(isPositive(alerts.failedSignInWindow()), "ahem.notify.alerts.failed-sign-in-window must be positive");
        require(isPositive(alerts.newAddressLookback()), "ahem.notify.alerts.new-address-lookback must be positive");
        require(alerts.actions().stream().allMatch(name -> NAME.matcher(name).matches()),
                "ahem.notify.alerts.actions takes upper case names separated by commas");
    }

    private static boolean isPositive(Duration duration) {
        return !duration.isZero() && !duration.isNegative();
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalStateException(message);
        }
    }
}
