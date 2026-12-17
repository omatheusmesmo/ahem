package dev.omatheusmesmo.ahem.api;

import java.net.URI;
import java.time.Instant;

/**
 * Authorization URL returned by {@code POST /api/v1/accounts/connect/{network}}.
 *
 * @param authorizationUrl URL to open in a browser to authorize the account
 * @param expiresAt when the pending OAuth state stops being accepted
 */
public record AccountConnectResponse(URI authorizationUrl, Instant expiresAt) {
}
