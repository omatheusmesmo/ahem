package dev.omatheusmesmo.ahem.adapter.out.notify;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.RestResponse;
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

    @Override
    public void send(URI target, String eventType, String signatureHeader, String jsonBody) {
        long timeoutMillis = Math.max(100L, config.webhookTimeout().toMillis());
        ClientRequestOptions options = ClientRequestOptions.builder()
                .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                .build();
        RestResponse<Void> response = client.post(target, eventType, signatureHeader, jsonBody, options);
        int status = response.getStatus();
        if (status >= 400) {
            LOG.warnf("Webhook endpoint returned HTTP %d for event %s", status, eventType);
        }
    }
}
