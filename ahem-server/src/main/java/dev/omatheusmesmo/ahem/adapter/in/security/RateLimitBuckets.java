package dev.omatheusmesmo.ahem.adapter.in.security;

/**
 * Names of the rate-limit buckets. Each bucket has a block under {@code quarkus.rate-limiter.buckets} in
 * {@code application.properties}, except {@link #PASSWORD_HASH}, which only names the audit key of a refused
 * password check. The {@code -instance} buckets are keyed by {@link #INSTANCE_KEY} and cap the whole
 * instance, so that many addresses cannot exceed them by rotating.
 */
public final class RateLimitBuckets {

    public static final String INSTANCE_KEY = "instance";

    public static final String UI_LOGIN = "ui-login";
    public static final String UI_LOGIN_INSTANCE = "ui-login-instance";
    public static final String UI_ANONYMOUS = "ui-anonymous";
    public static final String OAUTH_TOKEN = "oauth-token";
    public static final String OAUTH_TOKEN_INSTANCE = "oauth-token-instance";
    public static final String OAUTH_DEVICE = "oauth-device";
    public static final String OAUTH_DEVICE_INSTANCE = "oauth-device-instance";
    public static final String DEVICE_CODE = "device-code";
    public static final String DEVICE_CODE_INSTANCE = "device-code-instance";
    public static final String OAUTH_REVOKE = "oauth-revoke";
    public static final String OAUTH_REVOKE_INSTANCE = "oauth-revoke-instance";
    public static final String OAUTH_REGISTER = "oauth-register";
    public static final String OAUTH_REGISTER_INSTANCE = "oauth-register-instance";
    public static final String OAUTH_CALLBACK = "oauth-callback";
    public static final String OAUTH_CALLBACK_INSTANCE = "oauth-callback-instance";
    public static final String OAUTH_METADATA = "oauth-metadata";
    public static final String PUBLIC_MEDIA_INVALID = "public-media-invalid";
    public static final String PUBLIC_MEDIA_INVALID_INSTANCE = "public-media-invalid-instance";
    public static final String API_401 = "api-401";
    public static final String API_401_INSTANCE = "api-401-instance";
    public static final String API_AUTHENTICATED = "api-authenticated";
    public static final String API_AUTHENTICATED_INSTANCE = "api-authenticated-instance";
    public static final String TOTP_CONFIRM = "totp-confirm";
    public static final String PASSWORD_HASH = "password-hash";

    private RateLimitBuckets() {
    }
}
