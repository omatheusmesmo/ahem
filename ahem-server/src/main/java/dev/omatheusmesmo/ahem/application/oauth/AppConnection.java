package dev.omatheusmesmo.ahem.application.oauth;

import java.util.UUID;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;

/**
 * The developer app chosen for a connection.
 *
 * @param appId the app of the user, or null for the app of the instance
 */
public record AppConnection(UUID appId, ResolvedClientCredentials credentials) {
}
