package dev.omatheusmesmo.ahem.adapter.out.notify;

import java.net.URI;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.client.api.ClientRequestOptions;

import io.quarkus.rest.client.reactive.Url;

/**
 * Without the outbound request log: the path of a webhook is often its secret.
 * <p>
 * The method returns nothing on purpose. With a {@code RestResponse<Void>} the client tries to read the body of a
 * successful answer as a {@code Void}, finds no reader and fails a delivery that arrived (a chat service answers
 * {@code ok}). An answer of 400 and above is thrown as a {@code WebApplicationException}.
 */
@RegisterRestClient(configKey = "notify-webhook")
public interface WebhookRestClient {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    void post(
            @Url URI target,
            @HeaderParam("X-Ahem-Event") String eventType,
            @HeaderParam("X-Ahem-Signature-256") String signatureHeader,
            String jsonBody,
            ClientRequestOptions options);
}
