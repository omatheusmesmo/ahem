package dev.omatheusmesmo.ahem.application.notify;

import java.net.URI;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.WebhookSender;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

/**
 * The one way to the notify webhook: serializes the payload, signs it when a secret is configured and sends it once.
 */
@ApplicationScoped
public class SignedWebhook {

    private final NotifyConfig config;
    private final WebhookSender sender;
    private final JqMapper jqMapper;

    public SignedWebhook(NotifyConfig config, WebhookSender sender, JqMapper jqMapper) {
        this.config = config;
        this.sender = sender;
        this.jqMapper = jqMapper;
    }

    public boolean isConfigured() {
        return url().isPresent();
    }

    public void send(String eventType, Object payload) {
        String rawUrl = url().orElseThrow(() -> new IllegalStateException("No webhook URL configured"));
        URI target = URI.create(rawUrl);
        String json = jqMapper.toJson(payload);
        String signature = config.webhookSecret()
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .map(secret -> WebhookNotifier.sign(secret, json))
                .orElse(null);
        sender.send(target, eventType, signature, json);
    }

    private Optional<String> url() {
        return config.webhookUrl().map(String::strip).filter(value -> !value.isEmpty());
    }
}
