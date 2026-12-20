package dev.omatheusmesmo.ahem.application.port;

import java.net.URI;

public interface WebhookSender {

    void send(URI target, String eventType, String signatureHeader, String jsonBody);
}
