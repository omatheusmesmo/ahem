package dev.omatheusmesmo.ahem.cli;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import dev.omatheusmesmo.ahem.cli.OAuthClient.DeviceCodeResponse;
import dev.omatheusmesmo.ahem.cli.OAuthClient.DevicePoll;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthTokenResponse;

/**
 * Waits for a person to approve a device sign-in (RFC 8628 section 3.5): polls no faster than the server asks, slows
 * down when told to or when rate limited, and gives up when the code expires or is refused.
 */
public final class DeviceLogin {

    private static final long DEFAULT_INTERVAL_SECONDS = 5;
    private static final long SLOW_DOWN_SECONDS = 5;
    private static final long MAX_BACKOFF_SECONDS = 60;

    /** How the wait between two polls is spent. */
    @FunctionalInterface
    public interface Pause {

        void sleep(Duration duration) throws InterruptedException;
    }

    private final OAuthClient oauth;
    private final Clock clock;
    private final Pause pause;

    public DeviceLogin(OAuthClient oauth, Clock clock, Pause pause) {
        this.oauth = oauth;
        this.clock = clock;
        this.pause = pause;
    }

    public OAuthTokenResponse await(ServerConnection connection, String tokenEndpoint, String clientId,
            DeviceCodeResponse device) throws CliException {
        Instant deadline = clock.instant().plusSeconds(device.expiresIn());
        long interval = device.interval() == null ? DEFAULT_INTERVAL_SECONDS : device.interval();
        long wait = interval;
        while (true) {
            sleep(wait);
            if (!clock.instant().isBefore(deadline)) {
                throw expired();
            }
            wait = interval;
            try {
                DevicePoll poll = oauth.pollDevice(connection, tokenEndpoint, clientId, device.deviceCode());
                if (poll.tokens() != null) {
                    return poll.tokens();
                }
                if ("slow_down".equals(poll.error())) {
                    interval += SLOW_DOWN_SECONDS;
                    wait = interval;
                } else if (!"authorization_pending".equals(poll.error())) {
                    throw refused(poll);
                }
            } catch (RateLimitedCliException limited) {
                Long asked = limited.retryAfterSeconds();
                wait = asked == null ? interval + SLOW_DOWN_SECONDS : Math.max(interval, asked);
            } catch (CliException failure) {
                if (failure.exitCode() != CliException.UNREACHABLE) {
                    throw failure;
                }
                interval = Math.clamp(interval * 2, 1, MAX_BACKOFF_SECONDS);
                wait = interval;
            }
        }
    }

    private void sleep(long seconds) throws CliException {
        try {
            pause.sleep(Duration.ofSeconds(seconds));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CliException(CliException.FAILURE, 0, "Sign-in interrupted", "Nothing was stored");
        }
    }

    private static CliException refused(DevicePoll poll) {
        if ("access_denied".equals(poll.error())) {
            return new CliException(CliException.AUTHENTICATION, 400, "Sign-in denied",
                    poll.description() == null ? "The sign-in was denied" : poll.description());
        }
        if ("expired_token".equals(poll.error())) {
            return expired();
        }
        return new CliException(CliException.AUTHENTICATION, 400, "OAuth token request failed",
                poll.description() == null ? poll.error() : poll.description());
    }

    private static CliException expired() {
        return new CliException(CliException.AUTHENTICATION, 400, "Sign-in expired",
                "Nobody approved the code in time. Run 'ahem auth login --device' again for a new one.");
    }
}
