package dev.omatheusmesmo.ahem.application.security;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

@ConfigMapping(prefix = "ahem.security")
public interface WebSecurityConfig {

    Totp totp();

    Lockout lockout();

    RateLimit rateLimit();

    Session session();

    StepUp stepUp();

    ApiKeyLifecycle apiKey();

    interface Totp {

        @WithDefault("true")
        boolean required();

        @WithDefault("Ahem")
        String issuer();
    }

    /**
     * Failed sign-ins. Passwords of a user with TOTP are throttled per username and client address, so one address
     * cannot lock the account. Second-factor failures and password failures of a user without TOTP lock the account.
     * A lock or a throttle lasts {@link #duration()}, and an expired one starts a new window.
     */
    interface Lockout {

        @WithDefault("5")
        int maxAttempts();

        @WithDefault("PT15M")
        Duration duration();

        @WithDefault("PT0S")
        Duration baseDelay();
    }

    /**
     * Every key under {@code ahem.security.rate-limit}. The values feed the {@code quarkus.rate-limiter.buckets}
     * entries in {@code application.properties} through {@code ${...}} references, so the defaults here are the
     * documented defaults of the self-hosting page. Each key is named explicitly, so that SmallRye accepts it
     * under this mapped prefix.
     */
    interface RateLimit {

        @WithDefault("4")
        int anonymousHashWaiters();

        @WithName("login-per-minute")
        @WithDefault("5")
        int loginPerMinute();

        @WithName("login-instance-per-minute")
        @WithDefault("50")
        int loginInstancePerMinute();

        @WithName("ui-anonymous-per-minute")
        @WithDefault("30")
        int uiAnonymousPerMinute();

        @WithName("oauth-token-per-minute")
        @WithDefault("10")
        int oauthTokenPerMinute();

        @WithName("oauth-token-instance-per-minute")
        @WithDefault("100")
        int oauthTokenInstancePerMinute();

        @WithName("oauth-device-per-minute")
        @WithDefault("5")
        int oauthDevicePerMinute();

        @WithName("oauth-device-instance-per-minute")
        @WithDefault("30")
        int oauthDeviceInstancePerMinute();

        @WithName("device-code-per-minute")
        @WithDefault("10")
        int deviceCodePerMinute();

        @WithName("device-code-instance-per-minute")
        @WithDefault("30")
        int deviceCodeInstancePerMinute();

        @WithName("oauth-revoke-per-minute")
        @WithDefault("10")
        int oauthRevokePerMinute();

        @WithName("oauth-revoke-instance-per-minute")
        @WithDefault("100")
        int oauthRevokeInstancePerMinute();

        @WithName("oauth-register-per-minute")
        @WithDefault("3")
        int oauthRegisterPerMinute();

        @WithName("oauth-register-instance-per-minute")
        @WithDefault("30")
        int oauthRegisterInstancePerMinute();

        @WithName("oauth-register-per-day")
        @WithDefault("50")
        int oauthRegisterPerDay();

        @WithName("oauth-callback-per-minute")
        @WithDefault("10")
        int oauthCallbackPerMinute();

        @WithName("oauth-callback-instance-per-minute")
        @WithDefault("100")
        int oauthCallbackInstancePerMinute();

        @WithName("oauth-metadata-per-minute")
        @WithDefault("30")
        int oauthMetadataPerMinute();

        @WithName("public-media-invalid-per-minute")
        @WithDefault("20")
        int publicMediaInvalidPerMinute();

        @WithName("public-media-invalid-instance-per-minute")
        @WithDefault("200")
        int publicMediaInvalidInstancePerMinute();

        @WithName("api-401-per-minute")
        @WithDefault("10")
        int api401PerMinute();

        @WithName("api-401-instance-per-minute")
        @WithDefault("100")
        int api401InstancePerMinute();

        @WithName("api-authenticated-per-minute")
        @WithDefault("300")
        int apiAuthenticatedPerMinute();

        @WithName("api-authenticated-instance-per-minute")
        @WithDefault("3000")
        int apiAuthenticatedInstancePerMinute();

        @WithName("audit-window")
        @WithDefault("PT5M")
        Duration auditWindow();

        @WithName("audit-instance-per-window")
        @WithDefault("100")
        int auditInstancePerWindow();

        @WithName("totp-confirm-per-minute")
        @WithDefault("5")
        int totpConfirmPerMinute();
    }

    interface Session {

        @WithDefault("PT30M")
        Duration idleTimeout();

        @WithDefault("PT12H")
        Duration absoluteTimeout();
    }

    interface StepUp {

        @WithDefault("PT15M")
        Duration maxAge();

        @WithDefault("5")
        int bulkApproveThreshold();
    }

    interface ApiKeyLifecycle {

        @WithDefault("90")
        int staleWarningDays();
    }
}
