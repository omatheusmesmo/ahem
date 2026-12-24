package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Chooses the Graph host of an account. The permissions recorded on the account say which setup connected it: Unified
 * Login uses the {@code instagram_*} family, and Instagram Login records none or the {@code instagram_business_*}
 * family.
 */
@ApplicationScoped
class InstagramGraphs {

    static final String UNIFIED_SCOPE = "instagram_basic";

    private final InstagramGraphApiClient instagramLogin;
    private final InstagramGraphApiClient unifiedLogin;

    InstagramGraphs(
            @RestClient InstagramLoginGraphClient instagramLogin,
            @RestClient InstagramUnifiedGraphClient unifiedLogin) {
        this.instagramLogin = instagramLogin;
        this.unifiedLogin = unifiedLogin;
    }

    static boolean isUnified(SocialAccount account) {
        return account.hasScope(UNIFIED_SCOPE);
    }

    InstagramAccess access(SocialAccount account, Secret secret) {
        return new InstagramAccess(isUnified(account) ? unifiedLogin : instagramLogin, secret);
    }
}
