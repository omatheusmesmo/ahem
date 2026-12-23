package dev.omatheusmesmo.ahem.cli;

import java.time.Instant;

public record Settings(String server, String apiKey, AuthMode authMode, OAuthSession oauth, boolean verbose,
        String profile) {

    public Settings(String server, String apiKey, AuthMode authMode, OAuthSession oauth) {
        this(server, apiKey, authMode, oauth, false, null);
    }

    public Settings(String server, String apiKey) {
        this(server, apiKey, apiKey == null || apiKey.isBlank() ? AuthMode.NONE : AuthMode.API_KEY, null);
    }

    public Settings withVerbose(boolean value) {
        return new Settings(server, apiKey, authMode, oauth, value, profile);
    }

    @Override
    public String toString() {
        return "Settings[server=" + server + ", authMode=" + authMode
                + ", credential=" + (apiKey == null && oauth == null ? "none" : "****") + "]";
    }

    public enum AuthMode {
        API_KEY("api-key"),
        OAUTH("oauth"),
        NONE("none");

        private final String label;

        AuthMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record OAuthSession(
            String accessToken,
            String refreshToken,
            Instant expiresAt,
            String clientId,
            String role) {

        @Override
        public String toString() {
            return "OAuthSession[clientId=" + clientId + ", role=" + role + ", expiresAt=" + expiresAt + "]";
        }
    }
}
