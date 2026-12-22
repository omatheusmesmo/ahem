package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Arrays;
import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.FormatResponse;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.content.TextUnit;
import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.Roles;

/**
 * The limits clients show counters from, so that none of them writes a number of its own.
 */
@Path("/api/v1/formats")
@Produces(MediaType.APPLICATION_JSON)
public class FormatResource {

    @GET
    @RolesAllowed(Roles.READER)
    public List<FormatResponse> list() {
        return Arrays.stream(PublicationFormat.values()).map(FormatResource::toResponse).toList();
    }

    private static FormatResponse toResponse(PublicationFormat format) {
        FormatLimits limits = FormatLimits.of(format);
        MediaConstraints media = limits.media();
        return new FormatResponse(
                format.name(),
                NetworkClientSettings.slug(format.network()),
                limits.textUnit().name(),
                limits.maxText(),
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
