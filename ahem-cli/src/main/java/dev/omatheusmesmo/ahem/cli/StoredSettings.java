package dev.omatheusmesmo.ahem.cli;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

@JqMapped
public record StoredSettings(
        String server,
        String apiKey,
        String output,
        Boolean pretty,
        Boolean noColor,
        String defaultSeries,
        String accessToken,
        String refreshToken,
        String expiresAt,
        String clientId,
        String role,
        StoredProxy proxy) {

    public static StoredSettings empty() {
        return new StoredSettings(null, null, null, null, null, null, null, null, null, null, null, null);
    }

    public StoredSettings withServer(String value) {
        return new StoredSettings(value, apiKey, output, pretty, noColor, defaultSeries,
                accessToken, refreshToken, expiresAt, clientId, role, proxy);
    }

    public StoredSettings withApiKey(String value) {
        return new StoredSettings(server, value, output, pretty, noColor, defaultSeries,
                accessToken, refreshToken, expiresAt, clientId, role, proxy);
    }

    public StoredSettings withOutput(String value) {
        return new StoredSettings(server, apiKey, value, pretty, noColor, defaultSeries,
                accessToken, refreshToken, expiresAt, clientId, role, proxy);
    }

    public StoredSettings withPretty(Boolean value) {
        return new StoredSettings(server, apiKey, output, value, noColor, defaultSeries,
                accessToken, refreshToken, expiresAt, clientId, role, proxy);
    }

    public StoredSettings withNoColor(Boolean value) {
        return new StoredSettings(server, apiKey, output, pretty, value, defaultSeries,
                accessToken, refreshToken, expiresAt, clientId, role, proxy);
    }

    public StoredSettings withDefaultSeries(String value) {
        return new StoredSettings(server, apiKey, output, pretty, noColor, value,
                accessToken, refreshToken, expiresAt, clientId, role, proxy);
    }

    public StoredSettings withOAuth(
            String newAccessToken,
            String newRefreshToken,
            String newExpiresAt,
            String newClientId,
            String newRole) {
        return new StoredSettings(server, apiKey, output, pretty, noColor, defaultSeries,
                newAccessToken, newRefreshToken, newExpiresAt, newClientId, newRole, proxy);
    }

    public StoredSettings withProxy(StoredProxy value) {
        return new StoredSettings(server, apiKey, output, pretty, noColor, defaultSeries,
                accessToken, refreshToken, expiresAt, clientId, role, value);
    }

    public StoredSettings clearOAuth() {
        return withOAuth(null, null, null, null, null);
    }
}
