package dev.omatheusmesmo.ahem.application.notify;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStatusChanged;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.application.task.AgendaLanguage;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

/**
 * Delivers an optional HMAC-SHA256 signed webhook after publication status transitions commit.
 * Delivery failures are logged and never affect publishing outcomes.
 */
@ApplicationScoped
public class WebhookNotifier {

    public static final String EVENT_NAME = "publication.status_changed";
    public static final String SIGNATURE_PREFIX = "sha256=";

    private static final Logger LOG = Logger.getLogger(WebhookNotifier.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MAX_REASON_LENGTH = 500;
    private static final int USER_QUEUE_CAPACITY = 100;
    private static final String PUBLICATION_PAGE = "/ui/publication?id=";

    private final ThreadPoolExecutor userDeliveries = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(USER_QUEUE_CAPACITY), Thread.ofVirtual().name("ahem-webhook-", 0).factory());
    private final OwnerScope ownerScope;

    private final SignedWebhook webhook;
    private final ChatCards cards;
    private final PublicationRepository publications;
    private final UserSettingsService settings;

    public WebhookNotifier(SignedWebhook webhook, ChatCards cards, PublicationRepository publications,
            UserSettingsService settings,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.webhook = webhook;
        this.cards = cards;
        this.publications = publications;
        this.settings = settings;
    }

    void onStatusChanged(@Observes PublicationStatusChanged event) {
        if (!shouldNotify(event.to())) {
            return;
        }
        try {
            Optional<Publication> found = publications.findByIdAcrossOwners(event.publicationId());
            if (found.isEmpty()) {
                return;
            }
            Publication publication = found.get();
            ownerScope.actingAs(publication.ownerId(), () -> {
                notifyOfStatus(event, publication);
                return null;
            });
        } catch (RuntimeException failure) {
            LOG.warnf("Webhook delivery failed for publication %s: %s", event.publicationId(),
                    failure.getClass().getSimpleName());
        }
    }

    private void notifyOfStatus(PublicationStatusChanged event, Publication publication) {
        Optional<UserSettingsService.Webhook> own = settings.webhook(publication.ownerId());
        if (own.isEmpty() && !usesInstanceWebhook(publication.ownerId())) {
            return;
        }
        String network = publication.network().name();
        String networkLabel = AgendaLanguage.EN.networkLabel(publication.network());
        PublicationNotice notice = PublicationNotice.of(event.to());
        String text = notice.sentence(networkLabel);
        WebhookPayload payload = new WebhookPayload(
                EVENT_NAME,
                text,
                event.publicationId().toString(),
                event.to().name(),
                event.from() != null ? event.from().name() : null,
                network,
                publication.postLink(),
                truncate(publication.failureReason()),
                event.at(),
                cards.card(notice.severity(), notice.title(), PUBLICATION_PAGE + event.publicationId(), event.at(),
                        ChatField.trusted("Network", networkLabel),
                        ChatField.link("Post", publication.postLink()),
                        ChatField.untrusted("Reason", publication.failureReason())));
        if (own.isPresent()) {
            enqueue(own.get(), payload);
        } else {
            webhook.send(EVENT_NAME, payload);
        }
    }

    /**
     * Sends a notice about something of this user to their webhook, or to the instance webhook for the operator.
     *
     * @return false when there is no webhook for this user
     */
    public boolean notifyOwner(UUID ownerId, String eventType, Object payload) {
        return ownerScope.actingAs(ownerId, () -> send(ownerId, eventType, payload));
    }

    private boolean send(UUID ownerId, String eventType, Object payload) {
        Optional<UserSettingsService.Webhook> own = settings.webhook(ownerId);
        if (own.isPresent()) {
            webhook.send(own.get().url(), own.get().secret(), eventType, payload);
            return true;
        }
        if (!usesInstanceWebhook(ownerId)) {
            return false;
        }
        webhook.send(eventType, payload);
        return true;
    }

    /** An address chosen by a user may be slow, and must not hold up publishing. */
    private void enqueue(UserSettingsService.Webhook target, WebhookPayload payload) {
        try {
            userDeliveries.execute(() -> deliver(target, payload));
        } catch (RejectedExecutionException full) {
            LOG.warnf("Webhook for publication %s dropped, the queue is full", payload.publicationId());
        }
    }

    private void deliver(UserSettingsService.Webhook target, WebhookPayload payload) {
        try {
            webhook.send(target.url(), target.secret(), EVENT_NAME, payload);
        } catch (RuntimeException failure) {
            LOG.warnf("Webhook delivery failed for publication %s: %s", payload.publicationId(),
                    failure.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void close() {
        userDeliveries.shutdown();
    }

    /**
     * The instance webhook belongs to the operator, so nobody else's permalinks or failure reasons reach it. It also
     * serves the operator's publications while they set no webhook of their own.
     */
    boolean usesInstanceWebhook(UUID ownerId) {
        return webhook.isConfigured() && settings.isOperator(ownerId);
    }

    public static boolean shouldNotify(PublicationStatus status) {
        return status == PublicationStatus.PUBLISHED
                || status == PublicationStatus.FAILED
                || status == PublicationStatus.NEEDS_ATTENTION;
    }

    public static String sign(String secret, String jsonBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(jsonBody.getBytes(StandardCharsets.UTF_8));
            return SIGNATURE_PREFIX + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Failed to compute webhook HMAC signature", failure);
        }
    }

    private static String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= MAX_REASON_LENGTH ? reason : reason.substring(0, MAX_REASON_LENGTH);
    }
}
