package dev.omatheusmesmo.ahem.adapter.out.notify;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.client.api.ClientRequestOptions;

import dev.omatheusmesmo.ahem.application.notify.NotifyConfig;
import dev.omatheusmesmo.ahem.application.port.WebhookSender;

@ApplicationScoped
class RestWebhookSender implements WebhookSender {

    private static final Logger LOG = Logger.getLogger(RestWebhookSender.class);

    private final WebhookRestClient client;
    private final NotifyConfig config;

    RestWebhookSender(@RestClient WebhookRestClient client, NotifyConfig config) {
        this.client = client;
        this.config = config;
    }

    /**
     * A refused delivery is logged here with the status of the answer, and one that got no answer with the class of
     * its root cause. Both are still thrown. The callers log only the class of a failure, because its message can hold
     * the address, and the status is what tells a wrong address from a body the endpoint does not take.
     */
    @Override
    public void send(URI target, String eventType, String signatureHeader, String jsonBody) {
        long timeoutMillis = Math.max(100L, config.webhookTimeout().toMillis());
        ClientRequestOptions options = ClientRequestOptions.builder()
                .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                .build();
        try {
            client.post(target, eventType, signatureHeader, jsonBody, options);
        } catch (WebApplicationException refused) {
            int status = refused.getResponse().getStatus();
            LOG.warnf("Webhook endpoint returned HTTP %d for event %s", status, eventType);
            throw refused;
        } catch (ProcessingException failed) {
            String cause = rootCause(failed).getClass().getSimpleName();
            LOG.warnf("Webhook delivery got no answer for event %s: %s", eventType, cause);
            throw failed;
        }
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
