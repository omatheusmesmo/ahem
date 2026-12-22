package dev.omatheusmesmo.ahem.adapter.out.notify;

import java.net.URI;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.client.api.ClientRequestOptions;

import io.quarkus.rest.client.reactive.Url;

/**
 * Without the outbound request log: the path of a webhook is often its secret.
 */
@RegisterRestClient(configKey = "notify-webhook")
public interface WebhookRestClient {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    RestResponse<Void> post(
            @Url URI target,
            @HeaderParam("X-Ahem-Event") String eventType,
            @HeaderParam("X-Ahem-Signature-256") String signatureHeader,
            String jsonBody,
            ClientRequestOptions options);
}
