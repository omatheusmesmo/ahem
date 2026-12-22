package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;

@RegisterRestClient(configKey = "linkedin-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/rest")
public interface LinkedInImagesApiClient {

    @POST
    @Path("/images")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    InitializeImageUploadResponse initializeUpload(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("LinkedIn-Version") String linkedInVersion,
            @HeaderParam("X-Restli-Protocol-Version") String restliProtocolVersion,
            @QueryParam("action") String action,
            InitializeImageUploadRequest body);

    record InitializeImageUploadRequest(InitializeImageUploadInner initializeUploadRequest) {
    }

    record InitializeImageUploadInner(String owner) {
    }

    record InitializeImageUploadResponse(InitializeImageUploadValue value) {
    }

    record InitializeImageUploadValue(
            String uploadUrl,
            String image) {
    }
}
