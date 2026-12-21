package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.net.URI;
import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.rest.client.reactive.Url;

@RegisterRestClient(configKey = "linkedin-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface LinkedInAnalyticsApiClient {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    AnalyticsResponse memberCreatorPostAnalytics(
            @Url URI url,
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("LinkedIn-Version") String linkedInVersion,
            @HeaderParam("X-Restli-Protocol-Version") String restliProtocolVersion);

    @JqMapped
    record AnalyticsResponse(List<AnalyticsElement> elements) {
    }

    @JqMapped
    record AnalyticsElement(Long count) {
    }
}
