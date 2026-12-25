package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.time.DayOfWeek;
import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.PostCreateRequest;
import dev.omatheusmesmo.ahem.api.PostResponse;
import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.PostService;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.Series;

@Path("/api/v1/series")
@Produces(MediaType.APPLICATION_JSON)
public class SeriesResource {

    private final SeriesService seriesService;
    private final PostService postService;

    private final CurrentActor currentActor;

    public SeriesResource(SeriesService seriesService, PostService postService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.seriesService = seriesService;
        this.postService = postService;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<SeriesResponse> create(@Valid SeriesCreateRequest request) {
        Series created = seriesService.create(currentActor.userId(), request.slug(), request.title(), request.timezone(),
                Series.weekdays(request.quietWeekdays()));
        return RestResponse.status(RestResponse.Status.CREATED, toResponse(created));
    }

    @GET
    @RolesAllowed(Roles.READER)
    public List<SeriesResponse> list(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return seriesService.list(currentActor.userId(), new PageRequest(page, size)).stream()
                .map(SeriesResource::toResponse)
                .toList();
    }

    @GET
    @Path("/{slug}")
    @RolesAllowed(Roles.READER)
    public SeriesResponse get(@PathParam("slug") String slug) {
        return toResponse(seriesService.getBySlug(currentActor.userId(), slug));
    }

    @PATCH
    @Path("/{slug}")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public SeriesResponse update(@PathParam("slug") String slug, @Valid SeriesUpdateRequest request) {
        return toResponse(seriesService.update(currentActor.userId(), slug, Series.weekdays(request.quietWeekdays())));
    }

    @POST
    @Path("/{slug}/posts")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<PostResponse> createPost(@PathParam("slug") String slug, @Valid PostCreateRequest request) {
        Post created = postService.create(currentActor.userId(), slug, request.ordinal(), request.slug(), request.title(),
                request.plannedDate());
        return RestResponse.status(RestResponse.Status.CREATED, toResponse(created));
    }

    @GET
    @Path("/{slug}/posts")
    @RolesAllowed(Roles.READER)
    public List<PostResponse> listPosts(
            @PathParam("slug") String slug,
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return postService.listBySeries(currentActor.userId(), slug, new PageRequest(page, size)).stream()
                .map(SeriesResource::toResponse)
                .toList();
    }

    private static SeriesResponse toResponse(Series series) {
        return new SeriesResponse(series.id(), series.slug(), series.title(), series.timezone().getId(),
                series.quietWeekdays().stream().map(DayOfWeek::name).toList());
    }

    private static PostResponse toResponse(Post post) {
        return new PostResponse(post.id(), post.seriesId(), post.ordinal(), post.slug(), post.title(),
                post.plannedDate());
    }
}
