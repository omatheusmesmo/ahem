package dev.omatheusmesmo.ahem.application.oauth;

import java.util.Locale;

import dev.omatheusmesmo.ahem.domain.Network;

/**
 * Why a connection did not finish, as far as the answer of the network says. Only documented or RFC 6749
 * error codes and reasons are recognised; the code itself is never shown.
 */
public enum ConnectionFailure {
    DENIED,
    REDIRECT_MISMATCH,
    APP_NOT_ALLOWED,
    BAD_CLIENT_CREDENTIALS,
    CODE_EXPIRED,
    BLOCKED_BY_ORGANIZATION,
    PERSONAL_ACCOUNT,
    IDENTITY_REFUSED,
    API_NOT_ENABLED,
    NO_CHANNEL,
    NETWORK_UNAVAILABLE,
    UNKNOWN;

    /** The {@code error} parameter of the redirect back to Ahem. */
    public static ConnectionFailure ofRedirectError(String error) {
        return switch (normalize(error)) {
            case "access_denied", "user_cancelled_login", "user_cancelled_authorize" -> DENIED;
            case "redirect_uri_mismatch" -> REDIRECT_MISMATCH;
            case "unauthorized_client", "unauthorized_scope_error", "invalid_scope" -> APP_NOT_ALLOWED;
            case "admin_policy_enforced", "org_internal" -> BLOCKED_BY_ORGANIZATION;
            case "server_error", "temporarily_unavailable" -> NETWORK_UNAVAILABLE;
            default -> UNKNOWN;
        };
    }

    /** The {@code error} field of the token endpoint. */
    public static ConnectionFailure ofTokenError(String error) {
        return switch (normalize(error)) {
            case "redirect_uri_mismatch", "invalid_redirect_uri" -> REDIRECT_MISMATCH;
            case "invalid_client" -> BAD_CLIENT_CREDENTIALS;
            case "unauthorized_client" -> APP_NOT_ALLOWED;
            case "invalid_grant" -> CODE_EXPIRED;
            case "server_error", "temporarily_unavailable" -> NETWORK_UNAVAILABLE;
            default -> UNKNOWN;
        };
    }

    /**
     * A client error of the identity lookup that followed a successful token exchange.
     *
     * @param reason the reason the network gave, or null when it gave none
     */
    public static ConnectionFailure ofIdentityRefusal(Network network, int status, String reason) {
        if (status == 429) {
            return NETWORK_UNAVAILABLE;
        }
        if (network != Network.YOUTUBE || reason == null) {
            return IDENTITY_REFUSED;
        }
        return switch (reason) {
            case "accessNotConfigured" -> API_NOT_ENABLED;
            case "youtubeSignupRequired" -> NO_CHANNEL;
            default -> IDENTITY_REFUSED;
        };
    }

    private static String normalize(String error) {
        return error == null ? "" : error.strip().toLowerCase(Locale.ROOT);
    }
}
