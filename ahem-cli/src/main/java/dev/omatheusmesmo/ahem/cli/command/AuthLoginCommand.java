package dev.omatheusmesmo.ahem.cli.command;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.BrowserLauncher;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Connections;
import dev.omatheusmesmo.ahem.cli.OAuthClient;
import dev.omatheusmesmo.ahem.cli.OAuthClient.ClientRegistrationResponse;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthServerMetadata;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthTokenResponse;
import dev.omatheusmesmo.ahem.cli.ServerConnection;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredSettings;
import dev.omatheusmesmo.ahem.cli.command.LoopbackCallbackServer.CallbackResult;
import io.quarkus.arc.Arc;

@CommandDefinition(generateHelp = true, name = "login", description = "Sign in through the browser using OAuth 2.1 and PKCE")
public class AuthLoginCommand extends DefaultAccountCommand {

    private static final String CLIENT_NAME = "ahem-cli";
    private static final String MANUAL_REDIRECT_URI = "http://127.0.0.1:8765/callback";
    private static final Set<String> ALLOWED_ROLES = Set.of("reader", "editor", "approver");
    private static final long LOGIN_TIMEOUT_SECONDS = 180;

    @Mixin
    GlobalOptions options;

    @Option(name = "role", description = "Requested role: reader, editor or approver")
    String role;

    @Option(name = "no-browser", hasValue = false, description = "Print the authorization URL and read the callback URL or code from standard input")
    boolean noBrowser;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String requestedRole = normalizeRole(role);
        OAuthClient oauth = Arc.container().instance(OAuthClient.class).get();
        Clock clock = Arc.container().instance(Clock.class).get();
        String server = session.settings().server();
        ServerConnection connection = Arc.container().instance(Connections.class).get().open(session.settings());
        OAuthServerMetadata metadata = oauth.discover(connection);
        String verifier = oauth.generateCodeVerifier();
        String challenge = OAuthClient.computeCodeChallenge(verifier);
        String state = oauth.generateState();

        String redirectUri;
        CallbackResult callback;
        ClientRegistrationResponse registration;
        if (noBrowser) {
            redirectUri = MANUAL_REDIRECT_URI;
            registration = oauth.register(connection, metadata.registrationEndpoint(), CLIENT_NAME, redirectUri);
            String authorizationUrl = oauth.buildAuthorizationUrl(
                    metadata.authorizationEndpoint(), registration.clientId(), redirectUri, state, challenge,
                    requestedRole);
            System.err.println("Open this URL in your browser to sign in:");
            System.err.println(authorizationUrl);
            System.err.println("Paste the redirected callback URL (or authorization code) and press Enter:");
            callback = readManualCallback(state);
        } else {
            try (LoopbackCallbackServer loopback = LoopbackCallbackServer.start()) {
                redirectUri = loopback.redirectUri();
                registration = oauth.register(connection, metadata.registrationEndpoint(), CLIENT_NAME, redirectUri);
                String authorizationUrl = oauth.buildAuthorizationUrl(
                        metadata.authorizationEndpoint(), registration.clientId(), redirectUri, state, challenge,
                        requestedRole);
                System.err.println("Opening browser to sign in. If it does not open, visit:");
                System.err.println(authorizationUrl);
                Arc.container().instance(BrowserLauncher.class).get().open(authorizationUrl);
                callback = loopback.await(LOGIN_TIMEOUT_SECONDS);
            }
        }
        validateCallback(callback, state);

        OAuthTokenResponse tokens = oauth.exchangeCode(
                connection, metadata.tokenEndpoint(), registration.clientId(), callback.code(), redirectUri, verifier);
        if (tokens.accessToken() == null || tokens.accessToken().isBlank()) {
            throw new CliException(CliException.AUTHENTICATION, 401,
                    "Login failed", "Server did not return an access token");
        }
        Instant expiresAt = tokens.expiresIn() == null ? null : clock.instant().plusSeconds(tokens.expiresIn());
        String grantedRole = tokens.scope() == null || tokens.scope().isBlank() ? requestedRole : tokens.scope();
        StoredSettings existing = session.store().read().orElse(StoredSettings.empty());
        session.store().write(existing
                .withServer(server)
                .withOAuth(
                        tokens.accessToken(),
                        tokens.refreshToken(),
                        expiresAt == null ? null : expiresAt.toString(),
                        registration.clientId(),
                        grantedRole));

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("authenticated", true);
        fields.put("authMode", "oauth");
        fields.put("server", server);
        fields.put("role", grantedRole);
        fields.put("expiresAt", expiresAt == null ? null : expiresAt.toString());
        fields.put("clientId", registration.clientId());
        fields.put("file", session.store().configFile().toString());
        session.output().print(fields);
        grantedRoleNotice(requestedRole, grantedRole).ifPresent(System.err::println);
    }

    /**
     * The server may grant another role than the one asked for (the consent page decides), and the stored
     * token then fails later on the first command that needs the missing role. Saying so at sign-in is the
     * only moment the cause is obvious.
     */
    static Optional<String> grantedRoleNotice(String requestedRole, String grantedRole) {
        if (requestedRole.equals(grantedRole)) {
            return Optional.empty();
        }
        return Optional.of("Warning: you asked for " + requestedRole + " and the server granted " + grantedRole
                + ". To get " + requestedRole + ", run 'ahem auth login --role=" + requestedRole
                + "' again and select " + requestedRole + " on the consent page before you authorize.");
    }

    private static String normalizeRole(String raw) throws CliException {
        if (raw == null || raw.isBlank()) {
            return "reader";
        }
        String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if (!ALLOWED_ROLES.contains(normalized)) {
            throw CliException.usage("--role must be reader, editor or approver");
        }
        return normalized;
    }

    static CallbackResult readManualCallback(String expectedState) throws CliException {
        try {
            String line = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
            if (line == null || line.isBlank()) {
                throw CliException.usage("No callback URL or authorization code was provided");
            }
            String trimmed = line.strip();
            if (trimmed.contains("://") || trimmed.startsWith("?") || trimmed.contains("code=")) {
                String query = trimmed;
                if (trimmed.contains("://")) {
                    query = URI.create(trimmed).getRawQuery();
                } else if (trimmed.startsWith("?")) {
                    query = trimmed.substring(1);
                }
                Map<String, String> params = LoopbackCallbackServer.parseQuery(query);
                return new CallbackResult(params.get("code"), params.get("state"),
                        params.get("error"), params.get("error_description"));
            }
            return new CallbackResult(trimmed, expectedState, null, null);
        } catch (IOException | IllegalArgumentException e) {
            throw CliException.usage("Could not parse the pasted callback URL or authorization code");
        }
    }

    private static void validateCallback(CallbackResult callback, String expectedState) throws CliException {
        if (callback.error() != null && !callback.error().isBlank()) {
            String detail = callback.errorDescription() == null || callback.errorDescription().isBlank()
                    ? callback.error()
                    : callback.errorDescription();
            throw new CliException(CliException.AUTHENTICATION, 401, "Authorization denied", detail);
        }
        if (callback.code() == null || callback.code().isBlank()) {
            throw new CliException(CliException.AUTHENTICATION, 401,
                    "Authorization failed", "Missing authorization code in callback");
        }
        if (callback.state() != null && !expectedState.equals(callback.state())) {
            throw new CliException(CliException.AUTHENTICATION, 401,
                    "Authorization failed", "Callback state did not match the login request");
        }
        if (callback.state() == null) {
            throw new CliException(CliException.AUTHENTICATION, 401,
                    "Authorization failed", "Missing state parameter in callback");
        }
    }
}
