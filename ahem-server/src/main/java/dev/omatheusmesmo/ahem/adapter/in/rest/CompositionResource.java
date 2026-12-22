package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyResponse;
import dev.omatheusmesmo.ahem.api.CompositionOverride;
import dev.omatheusmesmo.ahem.api.CompositionPlannedItemResponse;
import dev.omatheusmesmo.ahem.api.CompositionPlannedResponse;
import dev.omatheusmesmo.ahem.api.CompositionPreviewResponse;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionPlan;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/posts/{id}/composition")
@Produces(MediaType.APPLICATION_JSON)
public class CompositionResource {

    private final CompositionService compositions;
    private final CurrentActor currentActor;

    public CompositionResource(CompositionService compositions, CurrentActor currentActor) {
        this.compositions = compositions;
        this.currentActor = currentActor;
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<CompositionResponse> save(
            @PathParam("id") UUID postId,
            @HeaderParam("If-Match") String ifMatch,
            @NotNull @Valid CompositionRequest request) {
        Long expected = ifMatch == null || ifMatch.isBlank() ? null : revision(ifMatch);
        return withEtag(compositions.save(currentActor.userId(), toDomain(postId, request), expected));
    }

    @GET
    @RolesAllowed(Roles.READER)
    public RestResponse<CompositionResponse> get(@PathParam("id") UUID postId) {
        return withEtag(compositions.get(currentActor.userId(), postId));
    }

    @POST
    @Path("/preview")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public CompositionPreviewResponse preview(@PathParam("id") UUID postId, @Valid CompositionRequest request) {
        Composition unsaved = request == null ? null : toDomain(postId, request);
        CompositionPlan plan = compositions.preview(currentActor.userId(), postId, unsaved);
        return new CompositionPreviewResponse(
                plan.publications().stream().map(CompositionResource::toResponse).toList(),
                CompositionResponses.findings(plan.findings()));
    }

    @POST
    @Path("/apply")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public CompositionApplyResponse apply(@PathParam("id") UUID postId,
            @Valid CompositionApplyRequest request) {
        boolean onlyValid = request != null && Boolean.TRUE.equals(request.onlyValid());
        var result = compositions.apply(currentActor.userId(), postId, onlyValid);
        return new CompositionApplyResponse(
                CompositionResponses.outcomes(result.created()),
                CompositionResponses.outcomes(result.updated()),
                CompositionResponses.outcomes(result.skipped()),
                CompositionResponses.outcomes(result.refused()),
                CompositionResponses.findings(result.findings()));
    }

    private static long revision(String ifMatch) {
        String trimmed = ifMatch.trim();
        if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException invalid) {
            throw new PreconditionFailedException("Invalid If-Match revision: " + ifMatch);
        }
    }

    private static RestResponse<CompositionResponse> withEtag(Composition composition) {
        CompositionResponse body = new CompositionResponse(composition.postId(), composition.title(),
                composition.body(), composition.aiGenerated(), composition.media(),
                composition.targets().stream().map(CompositionResource::toResponse).toList(),
                composition.revision());
        return RestResponse.ResponseBuilder.ok(body)
                .header("ETag", "\"" + composition.revision() + "\"")
                .build();
    }

    private static Composition toDomain(UUID postId, CompositionRequest request) {
        return new Composition(postId, request.title(), request.body(), Boolean.TRUE.equals(request.aiGenerated()),
                request.media(), request.targets().stream().map(CompositionResource::toDomain).toList(), null);
    }

    private static CompositionTarget toDomain(CompositionTargetRequest request) {
        CompositionOverride override = request.override() != null ? request.override()
                : new CompositionOverride(null, null, null, null);
        List<PublicationItem> items = override.items() == null ? null
                : PublicationResource.toDomainItems(override.items());
        return new CompositionTarget(request.accountId(), format(request.format()),
                request.scheduledAt() == null ? null : request.scheduledAt().toInstant(),
                Boolean.TRUE.equals(request.single()), request.madeForKids(), override.title(), override.text(),
                override.media(), items);
    }

    private static PublicationFormat format(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return PublicationFormat.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new DomainException("Invalid format: " + raw);
        }
    }

    private static CompositionTargetRequest toResponse(CompositionTarget target) {
        CompositionOverride override = null;
        if (target.title() != null || target.text() != null || target.media() != null || target.items() != null) {
            override = new CompositionOverride(target.title(), target.text(), target.media(),
                    target.items() == null ? null
                            : target.items().stream().map(CompositionResource::toRequest).toList());
        }
        return new CompositionTargetRequest(target.accountId(),
                target.format() == null ? null : target.format().name(),
                target.scheduledAt() == null ? null
                        : OffsetDateTime.ofInstant(target.scheduledAt(), ZoneOffset.UTC),
                target.singlePost(), target.madeForKids(), override);
    }

    private static PublicationItemRequest toRequest(PublicationItem item) {
        return new PublicationItemRequest(item.position(), item.title(), item.text(),
                item.media().stream()
                        .map(media -> new PublicationMediaRequest(media.mediaAssetId(), media.position(),
                                media.role().name(), media.altText()))
                        .toList(),
                item.altText());
    }

    private static CompositionPlannedResponse toResponse(CompositionPlan.Planned planned) {
        List<CompositionPlannedItemResponse> items = planned.items().stream()
                .map(item -> new CompositionPlannedItemResponse(item.position(), item.title(), item.text(),
                        FormatLimits.of(planned.format()).textUnit().measure(item.text()),
                        item.media().stream()
                                .map(media -> new PublicationMediaResponse(media.mediaAssetId(), media.position(),
                                        media.role().name(), media.altText()))
                                .toList(),
                        item.altText()))
                .toList();
        return new CompositionPlannedResponse(planned.accountId(), NetworkClientSettings.slug(planned.network()),
                planned.format() == null ? null : planned.format().name(), planned.scheduledAt(),
                planned.madeForKids(), items);
    }
}
