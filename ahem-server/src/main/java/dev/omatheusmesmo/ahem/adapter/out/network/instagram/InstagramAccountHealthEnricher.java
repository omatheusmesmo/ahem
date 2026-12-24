package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitResponse;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AccountHealthEnricher;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;

/**
 * Adds the Instagram content publishing quota and Meta's 28 day unused-permission hint.
 */
@ApplicationScoped
public class InstagramAccountHealthEnricher implements AccountHealthEnricher {

    static final String PERMISSION_HINT = permissionHint(
            "instagram_business_basic, instagram_business_content_publish and instagram_business_manage_insights");

    static final String UNIFIED_PERMISSION_HINT = permissionHint(
            "instagram_basic, instagram_content_publish and instagram_manage_insights");

    private static final Logger LOG = Logger.getLogger(InstagramAccountHealthEnricher.class);
    private static final String QUOTA_FIELDS = "quota_usage,config";

    private final InstagramGraphs graphs;
    private final InstagramNetworkConfig instagramConfig;
    private final OAuthConfig oauthConfig;
    private final CredentialVault vault;

    InstagramAccountHealthEnricher(
            InstagramGraphs graphs,
            InstagramNetworkConfig instagramConfig,
            OAuthConfig oauthConfig,
            CredentialVault vault) {
        this.graphs = graphs;
        this.instagramConfig = instagramConfig;
        this.oauthConfig = oauthConfig;
        this.vault = vault;
    }

    @Override
    public Network network() {
        return Network.INSTAGRAM;
    }

    @Override
    public AccountHealth enrich(AccountHealth health) {
        String hint = InstagramGraphs.isUnified(health.account()) ? UNIFIED_PERMISSION_HINT : PERMISSION_HINT;
        if (health.account().networkAppId() == null
                && !NetworkClientSettings.isConfigured(oauthConfig, Network.INSTAGRAM)) {
            return health.withPublishingQuota(null, null, hint);
        }
        String externalId = health.account().externalId();
        if (externalId == null || externalId.isBlank()) {
            return health.withPublishingQuota(null, null, hint);
        }
        Credential access = vault.read(health.account().id(), CredentialKind.ACCESS_TOKEN).orElse(null);
        if (access == null) {
            return health.withPublishingQuota(null, null, hint);
        }
        try {
            InstagramAccess graph = graphs.access(health.account(), access.secret());
            PublishingLimitResponse response = graph.api().contentPublishingLimit(
                    instagramConfig.apiVersion(), externalId, QUOTA_FIELDS, graph.token());
            Integer used = null;
            Integer limit = null;
            if (response != null && response.data() != null && !response.data().isEmpty()) {
                PublishingLimitEntry entry = response.data().get(0);
                if (entry != null) {
                    used = entry.quotaUsage();
                    if (entry.config() != null) {
                        limit = entry.config().quotaTotal();
                    }
                }
            }
            return health.withPublishingQuota(used, limit, hint);
        } catch (RuntimeException failure) {
            LOG.warnf("Instagram publishing quota lookup failed for account %s (%s)",
                    health.account().id(), failure.getClass().getSimpleName());
            return health.withPublishingQuota(null, null, hint);
        }
    }

    private static String permissionHint(String permissions) {
        return "Meta suspends Instagram permissions that stay unused for 28 days. "
                + "Publish or read insights at least once in that window so this account keeps " + permissions + ".";
    }
}
