package dev.omatheusmesmo.ahem.application.notify;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStatusChanged;
import dev.omatheusmesmo.ahem.domain.AppUser;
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

    private final SignedWebhook webhook;
    private final PublicationRepository publications;
    private final AppUserRepository users;

    public WebhookNotifier(SignedWebhook webhook, PublicationRepository publications, AppUserRepository users) {
        this.webhook = webhook;
        this.publications = publications;
        this.users = users;
    }

    void onStatusChanged(@Observes PublicationStatusChanged event) {
        if (!shouldNotify(event.to())) {
            return;
        }
        if (!webhook.isConfigured()) {
            return;
        }
        try {
            Optional<Publication> found = publications.findByIdAcrossOwners(event.publicationId())
                    .filter(publication -> belongsToOperator(publication.ownerId()));
            if (found.isEmpty()) {
                return;
            }
            Publication publication = found.get();
            String network = publication.network().name();
            String permalink = publication.permalink();
            String reason = truncate(publication.failureReason());
            webhook.send(EVENT_NAME, new WebhookPayload(
                    EVENT_NAME,
                    text(event.to(), network),
                    event.publicationId().toString(),
                    event.to().name(),
                    event.from() != null ? event.from().name() : null,
                    network,
                    permalink,
                    reason,
                    event.at()));
        } catch (RuntimeException failure) {
            LOG.warnf("Webhook delivery failed for publication %s: %s", event.publicationId(),
                    failure.getClass().getSimpleName());
        }
    }

    /** The webhook belongs to the operator, so nobody else's permalinks or failure reasons reach it. */
    private boolean belongsToOperator(UUID ownerId) {
        return users.findById(ownerId).filter(AppUser::isInstanceAdmin).isPresent();
    }

    private static String text(PublicationStatus status, String network) {
        return "Ahem publication " + status.name() + (network == null ? "" : " on " + network);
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
