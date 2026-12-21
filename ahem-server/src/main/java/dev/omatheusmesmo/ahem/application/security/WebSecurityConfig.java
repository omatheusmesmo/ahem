package dev.omatheusmesmo.ahem.application.security;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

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

    interface RateLimit {

        @WithDefault("20")
        int loginPerMinute();

        @WithDefault("30")
        int oauthCallbackPerMinute();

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
