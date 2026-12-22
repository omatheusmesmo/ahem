package dev.omatheusmesmo.ahem.application.notify;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStatusChanged;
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

    public WebhookNotifier(SignedWebhook webhook, PublicationRepository publications) {
        this.webhook = webhook;
        this.publications = publications;
    }

    void onStatusChanged(@Observes PublicationStatusChanged event) {
        if (!shouldNotify(event.to())) {
            return;
        }
        if (!webhook.isConfigured()) {
            return;
        }
        try {
            Optional<Publication> found = publications.findById(event.publicationId());
            String network = found.map(pub -> pub.network().name()).orElse(null);
            String permalink = found.map(Publication::permalink).orElse(null);
            String reason = found.map(Publication::failureReason).map(WebhookNotifier::truncate).orElse(null);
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
