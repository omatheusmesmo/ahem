package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;

@RegisterRestClient(configKey = "youtube-analytics-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/v2")
public interface YouTubeAnalyticsApiClient {

    @GET
    @Path("/reports")
    @Produces(MediaType.APPLICATION_JSON)
    String reports(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("ids") String ids,
            @QueryParam("startDate") String startDate,
            @QueryParam("endDate") String endDate,
            @QueryParam("metrics") String metrics,
            @QueryParam("filters") String filters);
}
