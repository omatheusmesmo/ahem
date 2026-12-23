package dev.omatheusmesmo.ahem.adapter.out.network;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.function.Predicate;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefreshDeferredException;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefusedException;
import dev.omatheusmesmo.ahem.application.publishing.RetryAfterParser;
import dev.omatheusmesmo.ahem.domain.Network;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

/**
 * Sorts the HTTP error of a token refresh into a refusal of the grant or a failure that may pass.
 * Only a 400 or a 401 whose body the network's own rule recognises is a refusal. Every other answer,
 * including a wrong client secret, leaves the account connected.
 */
public final class TokenRefreshFailures {

    private TokenRefreshFailures() {
    }

    public static OAuthProviderException classify(Network network, WebApplicationException failure,
            Predicate<JqValue> grantRefused, Clock clock) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String slug = NetworkClientSettings.slug(network);
        if ((status == 400 || status == 401) && grantRefused.test(body(response))) {
            return new TokenRefusedException("The " + slug + " refresh token was refused; reconnect the account");
        }
        return new TokenRefreshDeferredException("Token refresh on " + slug + " returned HTTP " + status,
                retryAfter(response, clock));
    }

    /**
     * The standard OAuth 2.0 answer for a refresh token that is invalid, expired or revoked.
     */
    public static boolean isInvalidGrant(JqValue body) {
        return "invalid_grant".equals(text(body, "error"));
    }

    /**
     * For the networks that answer {@code invalid_request} for a dead refresh token and also for a
     * malformed request, so only the description tells them apart.
     */
    public static boolean isInvalidRequest(JqValue body, String description) {
        String actual = text(body, "error_description");
        return "invalid_request".equals(text(body, "error")) && actual != null
                && actual.toLowerCase(Locale.ROOT).contains(description);
    }

    private static String text(JqValue body, String field) {
        JqValue value = body.getField(field);
        return value.isNull() ? null : value.asText();
    }

    private static Duration retryAfter(Response response, Clock clock) {
        Duration asked = RetryAfterParser.max(
                RetryAfterParser.parseRetryAfter(response.getHeaderString("retry-after"), clock),
                RetryAfterParser.parseInstagramBusinessUseCaseDelay(
                        response.getHeaderString("x-business-use-case-usage")));
        if (asked == null && response.getStatus() == 429) {
            return RetryAfterParser.parseEpochSecondsReset(response.getHeaderString("x-rate-limit-reset"), clock,
                    null);
        }
        return asked;
    }

    private static JqValue body(Response response) {
        if (response.hasEntity()) {
            try {
                return JqValues.parse(response.readEntity(String.class));
            } catch (RuntimeException unreadable) {
                return JqValues.parse("{}");
            }
        }
        return JqValues.parse("{}");
    }
}
