package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.io.File;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import io.quarkus.rest.client.reactive.Url;

@RegisterRestClient(configKey = "youtube-api")
public interface YouTubeResumableUploadClient {

    @PUT
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    RestResponse<String> uploadChunk(
            @Url String sessionUri,
            @HeaderParam("Content-Type") String contentType,
            @HeaderParam("Content-Length") long contentLength,
            @HeaderParam("Content-Range") String contentRange,
            File body);

    @PUT
    RestResponse<String> queryStatus(
            @Url String sessionUri,
            @HeaderParam("Content-Length") long contentLength,
            @HeaderParam("Content-Range") String contentRange);
}
