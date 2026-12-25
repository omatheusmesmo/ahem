package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionRefusedException;
import dev.omatheusmesmo.ahem.application.media.MediaInUseException;
import dev.omatheusmesmo.ahem.application.media.PublicMediaNotFoundException;
import dev.omatheusmesmo.ahem.application.media.UnsupportedMediaTypeException;
import dev.omatheusmesmo.ahem.application.media.UploadRefusedException;
import dev.omatheusmesmo.ahem.application.metrics.MetricsRetryableException;
import dev.omatheusmesmo.ahem.application.oauth.NetworkNotConfiguredException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthCallbackException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.security.LastInstanceAdminException;
import dev.omatheusmesmo.ahem.application.security.LockdownActiveException;
import dev.omatheusmesmo.ahem.application.security.SecondFactorRequiredException;
import dev.omatheusmesmo.ahem.application.security.StepUpRequiredException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.application.vault.UnknownVaultKeyException;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.IllegalStatusTransitionException;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Roles;

/**
 * Exists only in the tests: operations that need a given role or fail in a given way, for behaviour
 * that no real resource exposes yet.
 */
@Path("/api/v1/probe")
@Produces(MediaType.TEXT_PLAIN)
public class ProbeResource {

    static final UUID RECORD = UUID.fromString("00000000-0000-0000-0000-00000000cafe");
    static final String INTERNAL_DETAIL = "jdbc:postgresql://db.internal/ahem password=hunter2";

    @GET
    @Path("/approve")
    @RolesAllowed(Roles.APPROVER)
    public String approve() {
        return "approved";
    }

    @GET
    @Path("/edit")
    @RolesAllowed(Roles.EDITOR)
    public String edit() {
        return "edited";
    }

    @GET
    @Path("/domain-rule")
    @RolesAllowed(Roles.READER)
    public String domainRule() {
        throw new DomainException("A publication needs a scheduled time before it can be scheduled");
    }

    @GET
    @Path("/illegal-transition")
    @RolesAllowed(Roles.READER)
    public String illegalTransition() {
        throw new IllegalStatusTransitionException(PublicationStatus.PUBLISHED, PublicationStatus.DRAFT);
    }

    @GET
    @Path("/concurrent-update")
    @RolesAllowed(Roles.READER)
    public String concurrentUpdate() {
        throw new ConcurrentUpdateException("Publication", RECORD);
    }

    @GET
    @Path("/unexpected")
    @RolesAllowed(Roles.READER)
    public String unexpected() {
        throw new IllegalStateException(INTERNAL_DETAIL);
    }

    @GET
    @Path("/problem/{kind}")
    @RolesAllowed(Roles.READER)
    public String problem(@PathParam("kind") String kind) {
        throw failure(kind);
    }

    private static RuntimeException failure(String kind) {
        return switch (ProblemType.valueOf(kind)) {
            case CALENDAR_RULE_VIOLATED -> new CalendarViolationException("The day is full", List.of());
            case COMPOSITION_REFUSED -> new CompositionRefusedException(List.of(), List.of());
            case CONCURRENT_UPDATE -> new ConcurrentUpdateException("Publication", RECORD);
            case DUPLICATE_RESOURCE -> new DuplicateResourceException("A series with that slug already exists");
            case ILLEGAL_STATUS_TRANSITION ->
                new IllegalStatusTransitionException(PublicationStatus.PUBLISHED, PublicationStatus.DRAFT);
            case KEY_PROVIDER_UNAVAILABLE -> new KeyProviderUnavailableException("probe", "The provider is down");
            case LAST_INSTANCE_ADMIN -> new LastInstanceAdminException();
            case LOCKDOWN_ACTIVE -> new LockdownActiveException();
            case MEDIA_IN_USE -> new MediaInUseException("A publication still uses this file");
            case MEDIA_LINK_NOT_FOUND -> new PublicMediaNotFoundException();
            case METRICS_UNAVAILABLE -> new MetricsRetryableException("Try again later", Duration.ofSeconds(30));
            case NETWORK_NOT_CONFIGURED -> new NetworkNotConfiguredException(Network.X, "X is not configured");
            case OAUTH_CALLBACK_FAILED -> new OAuthCallbackException("The state is unknown");
            case OAUTH_PROVIDER_ERROR -> new OAuthProviderException("The network refused the code");
            case PASSWORD_CHECK_BUSY -> new PasswordHashBusyException();
            case PRECONDITION_FAILED -> new PreconditionFailedException("The version does not match");
            case RESOURCE_NOT_FOUND -> new ResourceNotFoundException("There is no publication " + RECORD);
            case RULE_VIOLATED -> new DomainException("A publication needs a scheduled time");
            case SECOND_FACTOR_REQUIRED -> new SecondFactorRequiredException();
            case STEP_UP_REQUIRED -> new StepUpRequiredException("Send a fresh code");
            case UNSUPPORTED_MEDIA_FILE -> new UnsupportedMediaTypeException("Only PNG files are accepted");
            case UPLOAD_LENGTH_MISMATCH ->
                new UploadRefusedException(UploadRefusedException.Reason.LENGTH_MISMATCH, "Send that exact file");
            case UPLOAD_TOO_LARGE ->
                new UploadRefusedException(UploadRefusedException.Reason.TOO_LARGE, "Send a smaller file");
            case VAULT_KEY_MISSING -> new UnknownVaultKeyException(7);
            case CSRF_TOKEN_INVALID, INVALID_REQUEST, PROXY_ASSERTION_REFUSED, PROXY_ASSERTION_UNAVAILABLE ->
                throw new NotFoundException("Not raised by an exception mapper of its own");
        };
    }
}
