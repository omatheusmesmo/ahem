package dev.omatheusmesmo.ahem.client;

import java.util.List;
import java.util.UUID;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyResponse;
import dev.omatheusmesmo.ahem.api.CompositionPreviewResponse;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.PostResponse;

/**
 * Posts and their compositions, as every REST client of the server calls them. The client interface that extends
 * this one declares the base path. Each method names the media type it accepts, because the Quarkus REST client
 * does not apply the {@code @Produces} of the extending interface to inherited methods.
 */
public interface CompositionApi {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/series/{slug}/posts")
    List<PostResponse> posts(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/posts/{id}/composition")
    CompositionResponse composition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/posts/{id}/composition")
    @Consumes(MediaType.APPLICATION_JSON)
    CompositionResponse saveComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            CompositionRequest request);

    @POST
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/posts/{id}/composition/preview")
    @Consumes(MediaType.APPLICATION_JSON)
    CompositionPreviewResponse previewComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            CompositionRequest request);

    @POST
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/posts/{id}/composition/apply")
    @Consumes(MediaType.APPLICATION_JSON)
    CompositionApplyResponse applyComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            CompositionApplyRequest request);
}
