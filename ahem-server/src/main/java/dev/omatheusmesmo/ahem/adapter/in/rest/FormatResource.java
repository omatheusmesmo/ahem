package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.FormatResponse;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.content.TextUnit;
import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * The limits clients show counters from, so that none of them writes a number of its own. The limit of an X
 * post depends on the account.
 */
@Path("/api/v1/formats")
@Produces(MediaType.APPLICATION_JSON)
public class FormatResource {

    private final AccountService accounts;
    private final CurrentActor currentActor;

    FormatResource(AccountService accounts, CurrentActor currentActor) {
        this.accounts = accounts;
        this.currentActor = currentActor;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public List<FormatResponse> list(@QueryParam("accountId") UUID accountId) {
        SocialAccount account = accountId == null ? null : requireAccount(accountId);
        return Arrays.stream(PublicationFormat.values()).map(format -> toResponse(format, account)).toList();
    }

    private SocialAccount requireAccount(UUID id) {
        return accounts.findById(currentActor.userId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no account " + id));
    }

    private static FormatResponse toResponse(PublicationFormat format, SocialAccount account) {
        FormatLimits limits = FormatLimits.of(format, account != null && account.longPosts());
        Integer longPosts = account == null && format == PublicationFormat.X_THREAD
                ? XTextLength.LONG_POST_MAX_LENGTH
                : null;
        MediaConstraints media = limits.media();
        return new FormatResponse(
                format.name(),
                NetworkClientSettings.slug(format.network()),
                limits.textUnit().name(),
                limits.maxText(),
                longPosts,
                limits.textUnit() == TextUnit.X_WEIGHTED ? XTextLength.URL_WEIGHT : null,
                limits.titleRequired(),
                limits.maxTitle(),
                limits.maxHashtags(),
                limits.maxMentions(),
                format == PublicationFormat.X_THREAD ? PublicationCreateRequest.MAX_ITEMS : 1,
                media.maxItems(),
                limits.maxMediaPerItem(),
                media.acceptedContentTypes().stream().sorted().toList(),
                media.maxSizeBytes(),
                media.minAspectRatio(),
                media.maxAspectRatio(),
                media.minDurationMs(),
                media.maxDurationMs());
    }
}
