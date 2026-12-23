package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInAnalyticsApiClient.AnalyticsElement;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInAnalyticsApiClient.AnalyticsResponse;
import dev.omatheusmesmo.ahem.application.network.linkedin.LinkedInNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.MetricsPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
@Priority(0)
public class LinkedInMetrics implements MetricsPort {

    public static final String PERMISSION_NOT_GRANTED = "LinkedIn analytics permission not granted";

    private static final String SHARE_URN_PREFIX = "urn:li:share:";
    private static final String UGC_URN_PREFIX = "urn:li:ugcPost:";
    private static final String DERIVED_LAG_NOTE = "Reaction, comment and reshare counts come from near-real-time derived processing and can differ from the LinkedIn UI.";

    private final LinkedInAnalyticsApiClient analyticsApi;
    private final PublishingAuth auth;
    private final LinkedInApiResponseHandler errors;
    private final LinkedInNetworkConfig linkedInConfig;
    private final SocialAccountRepository accounts;
    private final String linkedInApiBaseUrl;

    LinkedInMetrics(
            @RestClient LinkedInAnalyticsApiClient analyticsApi,
            PublishingAuth auth,
            LinkedInApiResponseHandler errors,
            LinkedInNetworkConfig linkedInConfig,
            SocialAccountRepository accounts,
            @ConfigProperty(name = "quarkus.rest-client.linkedin-api.url") String linkedInApiBaseUrl) {
        this.analyticsApi = analyticsApi;
        this.auth = auth;
        this.errors = errors;
        this.linkedInConfig = linkedInConfig;
        this.accounts = accounts;
        this.linkedInApiBaseUrl = linkedInApiBaseUrl;
    }

    @Override
    public Network network() {
        return Network.LINKEDIN;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.LINKEDIN_DOCUMENT, PublicationFormat.LINKEDIN_VIDEO,
                PublicationFormat.LINKEDIN_POST);
    }

    @Override
    public CollectResult collect(Publication publication) {
        String postUrn = publication.externalId();
        if (postUrn == null || postUrn.isBlank()) {
            return new CollectResult.Unavailable("Publication has no LinkedIn post URN");
        }
        Optional<SocialAccount> account = accounts.findById(publication.ownerId(), publication.accountId());
        if (account.isEmpty()
                || !account.get().hasScope(LinkedInOAuthProvider.ANALYTICS_SCOPE)
                || !linkedInConfig.hasAnalyticsCredentials()) {
            return new CollectResult.Unavailable(PERMISSION_NOT_GRANTED);
        }

        String trimmedUrn = postUrn.trim();
        Optional<String> entityParam = buildEntityParam(trimmedUrn);
        if (entityParam.isEmpty()) {
            return new CollectResult.Unavailable("Unsupported LinkedIn post URN: " + trimmedUrn);
        }

        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        Map<MetricQueryType, Long> counts = new EnumMap<>(MetricQueryType.class);

        for (MetricQueryType queryType : MetricQueryType.values()) {
            URI requestUri = buildAnalyticsUri(linkedInApiBaseUrl, entityParam.get(), queryType.name());
            AnalyticsResponse response;
            try {
                response = auth.call(publication.accountId(),
                        authorization -> analyticsApi.memberCreatorPostAnalytics(
                                requestUri, authorization, version, protocol));
            } catch (WebApplicationException failure) {
                int status = failure.getResponse().getStatus();
                if (!queryType.required && (status == 400 || status == 404)) {
                    continue;
                }
                return errors.toCollectResult(failure);
            } catch (IllegalStateException missingCredential) {
                return new CollectResult.Unavailable(missingCredential.getMessage());
            }
            Long value = extractCount(response);
            if (value != null) {
                counts.put(queryType, value);
            }
        }

        MetricValues values = new MetricValues(
                counts.get(MetricQueryType.IMPRESSION),
                counts.get(MetricQueryType.REACTION),
                counts.get(MetricQueryType.COMMENT),
                counts.get(MetricQueryType.RESHARE),
                counts.get(MetricQueryType.POST_SAVE),
                counts.get(MetricQueryType.PROFILE_VIEW_FROM_CONTENT),
                counts.get(MetricQueryType.FOLLOWER_GAINED_FROM_CONTENT),
                counts.get(MetricQueryType.LINK_CLICKS),
                null,
                null);
        return new CollectResult.Collected(values, buildNote(counts));
    }

    static Optional<String> buildEntityParam(String postUrn) {
        if (postUrn == null || postUrn.isBlank()) {
            return Optional.empty();
        }
        String trimmed = postUrn.trim();
        String encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8).replace("+", "%20");
        if (trimmed.startsWith(SHARE_URN_PREFIX)) {
            return Optional.of("(share:" + encoded + ")");
        }
        if (trimmed.startsWith(UGC_URN_PREFIX)) {
            return Optional.of("(ugc:" + encoded + ")");
        }
        return Optional.empty();
    }

    static URI buildAnalyticsUri(String baseUrl, String entityParam, String queryType) {
        String cleanBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return URI.create(cleanBase
                + "/rest/memberCreatorPostAnalytics?q=entity&entity="
                + entityParam
                + "&queryType="
                + queryType
                + "&aggregation=TOTAL");
    }

    static Long extractCount(AnalyticsResponse response) {
        if (response == null || response.elements() == null || response.elements().isEmpty()) {
            return null;
        }
        long sum = 0L;
        boolean found = false;
        for (AnalyticsElement element : response.elements()) {
            if (element != null && element.count() != null && element.count() >= 0L) {
                sum += element.count();
                found = true;
            }
        }
        return found ? sum : null;
    }

    private static String buildNote(Map<MetricQueryType, Long> counts) {
        List<String> extras = new ArrayList<>();
        Long membersReached = counts.get(MetricQueryType.MEMBERS_REACHED);
        if (membersReached != null) {
            extras.add("members_reached=" + membersReached);
        }
        Long postSend = counts.get(MetricQueryType.POST_SEND);
        if (postSend != null) {
            extras.add("post_send=" + postSend);
        }
        if (extras.isEmpty()) {
            return DERIVED_LAG_NOTE;
        }
        return String.join(", ", extras) + ". " + DERIVED_LAG_NOTE;
    }

    enum MetricQueryType {
        IMPRESSION(true),
        MEMBERS_REACHED(true),
        REACTION(true),
        COMMENT(true),
        RESHARE(true),
        POST_SAVE(false),
        POST_SEND(false),
        LINK_CLICKS(false),
        FOLLOWER_GAINED_FROM_CONTENT(false),
        PROFILE_VIEW_FROM_CONTENT(false);

        final boolean required;

        MetricQueryType(boolean required) {
            this.required = required;
        }
    }
}
