package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.io.File;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.quarkus.rest.client.reactive.Url;

@RegisterRestClient(configKey = "linkedin-upload")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface LinkedInBinaryUploadClient {

    @PUT
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    RestResponse<Void> upload(
            @Url String uploadUrl,
            @HeaderParam("Authorization") String authorization,
            File body);

    @PUT
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    RestResponse<Void> uploadVideoPart(
            @Url String uploadUrl,
            @HeaderParam("Content-Length") long contentLength,
            @HeaderParam("Content-Range") String contentRange,
            File body);
}
