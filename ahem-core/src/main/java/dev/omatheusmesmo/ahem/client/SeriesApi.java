package dev.omatheusmesmo.ahem.client;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;

/**
 * Changes to a series, as every REST client of the server calls them. The client interface that extends this one
 * declares the base path. Each method names the media type it accepts, because the Quarkus REST client does not
 * apply the {@code @Produces} of the extending interface to inherited methods.
 */
public interface SeriesApi {

    @POST
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/series")
    @Consumes(MediaType.APPLICATION_JSON)
    SeriesResponse createSeries(
            @HeaderParam("Authorization") String authorization,
            SeriesCreateRequest request);

    @PATCH
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/series/{slug}")
    @Consumes(MediaType.APPLICATION_JSON)
    SeriesResponse updateSeries(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            SeriesUpdateRequest request);

    @POST
    @Produces(MediaType.APPLICATION_JSON)
    @Path("/series/{slug}/shift")
    @Consumes(MediaType.APPLICATION_JSON)
    SeriesShiftResponse shiftSeries(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            SeriesShiftRequest request);
}
