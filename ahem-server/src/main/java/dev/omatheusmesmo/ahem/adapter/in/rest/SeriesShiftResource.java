package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;
import dev.omatheusmesmo.ahem.api.ShiftedPublicationResponse;
import dev.omatheusmesmo.ahem.api.SkippedPublicationResponse;
import dev.omatheusmesmo.ahem.application.content.SeriesShiftService;
import dev.omatheusmesmo.ahem.application.content.SeriesShiftService.Shift;
import dev.omatheusmesmo.ahem.application.limits.LimitsService.Reschedule;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;

@Path("/api/v1/series/{slug}/shift")
@Produces(MediaType.APPLICATION_JSON)
public class SeriesShiftResource {

    private final SeriesShiftService shifts;
    private final SecurityIdentity identity;
    private final CurrentActor currentActor;
    private final ApprovalAudit approvalAudit;

    public SeriesShiftResource(SeriesShiftService shifts, SecurityIdentity identity, CurrentActor currentActor,
            ApprovalAudit approvalAudit) {
        this.shifts = shifts;
        this.identity = identity;
        this.currentActor = currentActor;
        this.approvalAudit = approvalAudit;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public SeriesShiftResponse shift(@PathParam("slug") String slug, @NotNull @Valid SeriesShiftRequest request) {
        boolean keepApproved = Boolean.TRUE.equals(request.keepApproved());
        if (keepApproved && !identity.hasRole(Roles.APPROVER)) {
            throw new ForbiddenException();
        }
        Shift shift = shifts.shift(currentActor.userId(), slug, request.from(), request.byDays(), keepApproved,
                Boolean.TRUE.equals(request.apply()), request.confirmationHash());
        if (shift.applied()) {
            shift.moves().stream()
                    .map(Reschedule::next)
                    .filter(publication -> publication.status() == PublicationStatus.APPROVED)
                    .forEach(approvalAudit::approved);
        }
        return toResponse(shift);
    }

    private static SeriesShiftResponse toResponse(Shift shift) {
        List<ShiftedPublicationResponse> publications = shift.moves().stream()
                .map(move -> new ShiftedPublicationResponse(
                        move.previous().id(),
                        move.previous().accountId(),
                        NetworkClientSettings.slug(move.previous().network()),
                        move.previous().status().name(),
                        move.next().status().name(),
                        move.previous().scheduledAt(),
                        move.next().scheduledAt(),
                        move.previous().madeForKids()))
                .toList();
        return new SeriesShiftResponse(
                shift.applied(),
                shift.findings().stream()
                        .anyMatch(finding -> FindingSeverity.ERROR.name().equals(finding.severity())),
                shift.series().timezone().getId(),
                shift.confirmationHash(),
                publications,
                shift.skipped().stream()
                        .map(publication -> new SkippedPublicationResponse(publication.id(),
                                NetworkClientSettings.slug(publication.network()), publication.status().name(),
                                publication.scheduledAt()))
                        .toList(),
                shift.moves().stream()
                        .filter(move -> move.previous().status() == PublicationStatus.APPROVED
                                && move.next().status() != PublicationStatus.APPROVED)
                        .map(move -> move.previous().id())
                        .toList(),
                shift.findings());
    }
}
