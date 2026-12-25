package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.BulkApproveResponse;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationStepResponse;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.ReviewedPublication;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.content.AllowedActions;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.content.PublicationService.BulkApproval;
import dev.omatheusmesmo.ahem.application.content.PublicationService.PublicationDetail;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Cursor;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Filter;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.SearchPage;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;

@Path("/api/v1/publications")
@Produces(MediaType.APPLICATION_JSON)
public class PublicationResource {

    private static final String REVIEW_VIEW = "review";
    private static final int MAX_REVIEW_SIZE = 20;

    private final PublicationService publicationService;
    private final SecurityIdentity identity;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    private final CurrentActor currentActor;

    public PublicationResource(
            PublicationService publicationService,
            SecurityIdentity identity,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.publicationService = publicationService;
        this.identity = identity;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<PublicationResponse> create(@Valid PublicationCreateRequest request) {
        PublicationFormat format = parseEnum(PublicationFormat.class, request.format(), "format");
        Instant scheduledAt = request.scheduledAt() == null ? null : request.scheduledAt().toInstant();
        List<PublicationItem> items = toDomainItems(request.items());
        PublicationDetail detail = publicationService.create(currentActor.userId(), request.postId(), request.accountId(),
                format,
                scheduledAt, request.effectiveAiGenerated(), request.madeForKids(), items);
        return withEtag(RestResponse.Status.CREATED, detail);
    }

    @GET
    @RolesAllowed(Roles.READER)
    public PublicationPageResponse list(
            @QueryParam("status") String rawStatus,
            @QueryParam("network") String rawNetwork,
            @QueryParam("accountId") UUID accountId,
            @QueryParam("series") String seriesSlug,
            @QueryParam("from") String rawFrom,
            @QueryParam("to") String rawTo,
            @QueryParam("cursor") String rawCursor,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size,
            @QueryParam("view") String view) {
        boolean review = isReview(view, size);
        PublicationStatus status = rawStatus == null || rawStatus.isBlank() ? null
                : parseEnum(PublicationStatus.class, rawStatus, "status");
        Network network = rawNetwork == null || rawNetwork.isBlank() ? null
                : NetworkPathParser.parse(rawNetwork.trim().toLowerCase(Locale.ROOT));
        Instant from = parseInstant(rawFrom, "from");
        Instant to = parseInstant(rawTo, "to");
        Cursor cursor = decodeCursor(rawCursor);

        Filter filter = new Filter(status, network, accountId,
                seriesSlug == null || seriesSlug.isBlank() ? null : seriesSlug, from, to);
        UUID userId = currentActor.userId();
        SearchPage page = publicationService.search(userId, filter, cursor, size);
        List<PublicationDetail> details = review ? publicationService.details(userId, page.items())
                : page.items().stream().map(pub -> new PublicationDetail(pub, List.of())).toList();
        Set<String> roles = identity.getRoles();
        List<PublicationResponse> responses = details.stream()
                .map(detail -> toResponse(detail.publication(), detail.steps(), roles))
                .toList();
        return new PublicationPageResponse(responses, encodeCursor(page.nextCursor()));
    }

    @GET
    @Path("/{id}")
    @RolesAllowed(Roles.READER)
    public RestResponse<PublicationResponse> get(@PathParam("id") UUID id) {
        PublicationDetail detail = publicationService.getDetail(currentActor.userId(), id);
        return withEtag(RestResponse.Status.OK, detail);
    }

    @PATCH
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<PublicationResponse> update(
            @PathParam("id") UUID id,
            @HeaderParam("If-Match") String ifMatch,
            @Valid PublicationUpdateRequest request) {
        long expectedVersion = parseIfMatch(ifMatch);
        Instant scheduledAt = request.scheduledAt() == null ? null : request.scheduledAt().toInstant();
        List<PublicationItem> items = request.items() == null ? null : toDomainItems(request.items());
        PublicationDetail detail = publicationService.update(currentActor.userId(), id, expectedVersion, scheduledAt,
                request.aiGenerated(),
                request.madeForKids(), items);
        return withEtag(RestResponse.Status.OK, detail);
    }

    @POST
    @Path("/{id}/schedule")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<PublicationResponse> schedule(
            @PathParam("id") UUID id,
            @Valid PublicationScheduleRequest request) {
        Instant explicit = request.scheduledAt() == null ? null : request.scheduledAt().toInstant();
        if (!Boolean.TRUE.equals(request.approve())) {
            return withEtag(RestResponse.Status.OK, publicationService.schedule(currentActor.userId(), id, explicit,
                    request.localDateTime(), request.zone()));
        }
        if (!identity.hasRole(Roles.APPROVER)) {
            throw new ForbiddenException();
        }
        PublicationDetail detail = publicationService.scheduleAndApprove(currentActor.userId(), id, explicit,
                request.localDateTime(), request.zone(), Boolean.TRUE.equals(request.force()), request.version());
        recordApproval(detail);
        return withEtag(RestResponse.Status.OK, detail);
    }

    @POST
    @Path("/{id}/approve")
    @RolesAllowed(Roles.APPROVER)
    public RestResponse<PublicationResponse> approve(
            @PathParam("id") UUID id,
            @QueryParam("version") @NotNull Long version,
            @QueryParam("force") @DefaultValue("false") boolean force) {
        PublicationDetail detail = publicationService.approve(currentActor.userId(), id, force, version);
        recordApproval(detail);
        return withEtag(RestResponse.Status.OK, detail);
    }

    @POST
    @Path("/{id}/unapprove")
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<PublicationResponse> unapprove(@PathParam("id") UUID id) {
        return withEtag(RestResponse.Status.OK, publicationService.unapprove(currentActor.userId(), id));
    }

    @POST
    @Path("/{id}/cancel")
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<PublicationResponse> cancel(@PathParam("id") UUID id) {
        return withEtag(RestResponse.Status.OK, publicationService.cancel(currentActor.userId(), id));
    }

    @POST
    @Path("/{id}/retry")
    @RolesAllowed(Roles.APPROVER)
    public RestResponse<PublicationResponse> retry(@PathParam("id") UUID id) {
        PublicationDetail detail = publicationService.retry(currentActor.userId(), id);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_RETRIED", id.toString(), "SUCCESS",
                actor.clientAddress());
        return withEtag(RestResponse.Status.OK, detail);
    }

    @POST
    @Path("/{id}/publish-now")
    @RolesAllowed(Roles.APPROVER)
    public RestResponse<PublicationResponse> publishNow(@PathParam("id") UUID id,
            @QueryParam("version") @NotNull Long version) {
        PublicationDetail detail = publicationService.publishNow(currentActor.userId(), id, version);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_PUBLISH_NOW", id.toString(), "SUCCESS",
                actor.clientAddress());
        return withEtag(RestResponse.Status.OK, detail);
    }

    @POST
    @Path("/approve")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.APPROVER)
    public RestResponse<BulkApproveResponse> bulkApprove(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @Valid BulkApproveRequest request) {
        if (request.ids() == null || request.ids().size() > stepUp.bulkApproveThreshold()) {
            stepUp.requireRestStepUp(totpCode);
        }
        Instant from = request.from() == null ? null : request.from().toInstant();
        Instant to = request.to() == null ? null : request.to().toInstant();
        boolean force = Boolean.TRUE.equals(request.force());
        Map<UUID, Long> reviewed = request.reviewed().stream()
                .collect(Collectors.toMap(ReviewedPublication::id, ReviewedPublication::version, (first, next) -> first));
        BulkApproval approval = publicationService.bulkApprove(currentActor.userId(), request.ids(), request.series(), from,
                to, force, reviewed);
        List<UUID> approved = approval.approved();
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_BULK_APPROVED",
                "count=" + approved.size(), "SUCCESS", actor.clientAddress());
        approval.due().forEach(due -> audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE",
                due.toString(), "SUCCESS", actor.clientAddress()));
        return RestResponse.ok(new BulkApproveResponse(approved, approved.size()));
    }

    private static boolean isReview(String view, int size) {
        if (view == null || view.isBlank()) {
            return false;
        }
        if (!REVIEW_VIEW.equals(view)) {
            throw new BadRequestException("Invalid view: " + view + ". Accepted values: " + REVIEW_VIEW);
        }
        if (size > MAX_REVIEW_SIZE) {
            throw new BadRequestException(
                    "size must be at most " + MAX_REVIEW_SIZE + " with view=" + REVIEW_VIEW + ", got " + size);
        }
        return true;
    }

    private void recordApproval(PublicationDetail detail) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        String target = detail.publication().id().toString();
        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED", target, "SUCCESS",
                actor.clientAddress());
        if (publicationService.approvedImmediately(detail.publication())) {
            audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE", target, "SUCCESS",
                    actor.clientAddress());
        }
    }

    private RestResponse<PublicationResponse> withEtag(RestResponse.Status status, PublicationDetail detail) {
        PublicationResponse body = toResponse(detail.publication(), detail.steps(), identity.getRoles());
        return RestResponse.ResponseBuilder.create(status, body)
                .header("ETag", "\"" + detail.publication().version() + "\"")
                .build();
    }

    private static PublicationResponse toResponse(Publication publication, List<PublicationStep> steps,
            Set<String> roles) {
        List<PublicationItemResponse> itemResponses = publication.items().stream()
                .map(item -> new PublicationItemResponse(
                        item.id(),
                        item.position(),
                        item.title(),
                        item.text(),
                        item.media().stream()
                                .map(m -> new PublicationMediaResponse(m.mediaAssetId(), m.position(), m.role().name(),
                                        m.altText()))
                                .toList(),
                        item.altText()))
                .toList();
        List<PublicationStepResponse> stepResponses = steps.stream()
                .map(step -> new PublicationStepResponse(
                        step.id(),
                        step.position(),
                        step.action(),
                        step.status().name(),
                        step.externalRef(),
                        step.attempts(),
                        step.waitCount(),
                        step.nextAttemptAt(),
                        step.lastError(),
                        step.updatedAt()))
                .toList();
        return new PublicationResponse(
                publication.id(),
                publication.postId(),
                publication.accountId(),
                NetworkClientSettings.slug(publication.network()),
                publication.format().name(),
                publication.status().name(),
                publication.scheduledAt(),
                publication.approvedAt(),
                publication.publishedAt(),
                publication.externalId(),
                publication.postLink(),
                publication.failureReason(),
                publication.aiGenerated(),
                publication.madeForKids(),
                publication.estimatedCostUsd(),
                publication.version() == null ? 0L : publication.version(),
                publication.createdAt(),
                publication.updatedAt(),
                itemResponses,
                stepResponses,
                AllowedActions.forCaller(publication.status(), roles));
    }

    static List<PublicationItem> toDomainItems(List<PublicationItemRequest> requests) {
        return requests.stream().map(req -> {
            List<PublicationItemMedia> media = req.media().stream()
                    .map(PublicationResource::toDomainMedia)
                    .toList();
            return new PublicationItem(UUID.randomUUID(), req.position(), req.title(), req.text(), media,
                    req.altText());
        }).toList();
    }

    private static PublicationItemMedia toDomainMedia(PublicationMediaRequest req) {
        MediaRole role = parseEnum(MediaRole.class, req.role(), "media role");
        return new PublicationItemMedia(req.mediaAssetId(), req.position(), role, req.altText());
    }

    static <E extends Enum<E>> E parseEnum(Class<E> enumType, String raw, String field) {
        try {
            return Enum.valueOf(enumType, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException invalid) {
            String accepted = Arrays.stream(enumType.getEnumConstants()).map(Enum::name)
                    .collect(Collectors.joining(", "));
            throw new DomainException("Invalid " + field + ": " + raw + ". Accepted values: " + accepted);
        }
    }

    private static Instant parseInstant(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (RuntimeException ignored) {
            try {
                return Instant.parse(raw);
            } catch (RuntimeException invalid) {
                throw new DomainException("Invalid ISO-8601 timestamp for " + field + ": " + raw);
            }
        }
    }

    private static long parseIfMatch(String header) {
        if (header == null || header.isBlank()) {
            throw new PreconditionFailedException("Missing If-Match header");
        }
        String trimmed = header.trim();
        if (trimmed.startsWith("W/")) {
            trimmed = trimmed.substring(2).trim();
        }
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length() >= 2) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException invalid) {
            throw new PreconditionFailedException("Invalid If-Match version: " + header);
        }
    }

    private static String encodeCursor(Cursor cursor) {
        if (cursor == null) {
            return null;
        }
        String raw = cursor.createdAt().getEpochSecond() + "." + cursor.createdAt().getNano() + "|" + cursor.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int sep = decoded.indexOf('|');
            if (sep <= 0) {
                throw new DomainException("Invalid pagination cursor");
            }
            String ts = decoded.substring(0, sep);
            int dot = ts.indexOf('.');
            long epochSeconds = Long.parseLong(ts.substring(0, dot));
            int nanos = Integer.parseInt(ts.substring(dot + 1));
            UUID id = UUID.fromString(decoded.substring(sep + 1));
            return new Cursor(Instant.ofEpochSecond(epochSeconds, nanos), id);
        } catch (RuntimeException invalid) {
            throw new DomainException("Invalid pagination cursor");
        }
    }
}
