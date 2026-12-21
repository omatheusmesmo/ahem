package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;

import dev.omatheusmesmo.ahem.api.ProblemResponse;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthServerMetadata;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthTokenResponse;
import dev.omatheusmesmo.ahem.cli.Settings.AuthMode;
import dev.omatheusmesmo.ahem.cli.Settings.OAuthSession;
import io.quarkus.arc.Unremovable;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;

@ApplicationScoped
@Unremovable
public class ApiGateway {

    private static final Duration REFRESH_SKEW = Duration.ofSeconds(60);

    private final OAuthClient oauthClient;
    private final SettingsStore store;
    private final Clock clock;

    public ApiGateway(OAuthClient oauthClient, SettingsStore store, Clock clock) {
        this.oauthClient = oauthClient;
        this.store = store;
        this.clock = clock;
    }

    public <T> T call(Settings settings, BiFunction<AhemApi, String, T> request) throws CliException {
        boolean refreshed = false;
        String token = settings.apiKey();
        if (settings.authMode() == AuthMode.OAUTH && settings.oauth() != null) {
            OAuthSession session = settings.oauth();
            if (session.refreshToken() != null && (token == null || isExpiringSoon(session.expiresAt()))) {
                token = refreshAndPersist(settings.server(), session).accessToken();
                refreshed = true;
            }
        }
        AhemApi api = QuarkusRestClientBuilder.newBuilder().baseUri(URI.create(settings.server())).build(AhemApi.class);
        try {
            return execute(api, settings.server(), token, request);
        } catch (CliException failure) {
            if (failure.status() == 401
                    && !refreshed
                    && settings.authMode() == AuthMode.OAUTH
                    && settings.oauth() != null
                    && settings.oauth().refreshToken() != null) {
                String renewed = refreshAndPersist(settings.server(), settings.oauth()).accessToken();
                return execute(api, settings.server(), renewed, request);
            }
            throw failure;
        } finally {
            close(api);
        }
    }

    public void callVoid(Settings settings, BiConsumer<AhemApi, String> request) throws CliException {
        call(settings, (api, authorization) -> {
            request.accept(api, authorization);
            return null;
        });
    }

    private boolean isExpiringSoon(Instant expiresAt) {
        if (expiresAt == null) {
            return false;
        }
        return !expiresAt.isAfter(clock.instant().plus(REFRESH_SKEW));
    }

    private OAuthTokenResponse refreshAndPersist(String server, OAuthSession session) throws CliException {
        OAuthTokenResponse response;
        try {
            OAuthServerMetadata metadata = oauthClient.discover(server);
            response = oauthClient.refresh(metadata.tokenEndpoint(), session.clientId(), session.refreshToken());
        } catch (CliException failure) {
            if (failure.exitCode() == CliException.UNREACHABLE) {
                throw failure;
            }
            throw new CliException(CliException.AUTHENTICATION, failure.status() == 0 ? 401 : failure.status(),
                    "OAuth session expired", "Run ahem auth login to sign in again");
        }
        if (response.accessToken() == null || response.accessToken().isBlank()) {
            throw new CliException(CliException.AUTHENTICATION, 401,
                    "OAuth session expired", "Run ahem auth login to sign in again");
        }
        Instant expiresAt = response.expiresIn() == null
                ? null
                : clock.instant().plusSeconds(response.expiresIn());
        String refreshToken = response.refreshToken() == null || response.refreshToken().isBlank()
                ? session.refreshToken()
                : response.refreshToken();
        String role = response.scope() == null || response.scope().isBlank()
                ? session.role()
                : response.scope();
        StoredSettings existing = store.read().orElse(StoredSettings.empty());
        store.write(existing.withOAuth(
                response.accessToken(),
                refreshToken,
                expiresAt == null ? null : expiresAt.toString(),
                session.clientId(),
                role));
        return response;
    }

    private static <T> T execute(AhemApi api, String server, String token, BiFunction<AhemApi, String, T> request)
            throws CliException {
        String authorization = token == null ? null : "Bearer " + token;
        try {
            return request.apply(api, authorization);
        } catch (WebApplicationException e) {
            throw fromResponse(e);
        } catch (ProcessingException e) {
            throw new CliException(CliException.UNREACHABLE, 0, "Server unreachable", server);
        }
    }

    private static CliException fromResponse(WebApplicationException e) {
        int status = e.getResponse().getStatus();
        int exitCode = status == 401 || status == 403 ? CliException.AUTHENTICATION : CliException.FAILURE;
        ProblemResponse problem = readProblem(e);
        if (problem == null) {
            return new CliException(exitCode, status, e.getResponse().getStatusInfo().getReasonPhrase(), null);
        }
        return new CliException(exitCode, status, problem.title(), problem.detail());
    }

    private static ProblemResponse readProblem(WebApplicationException e) {
        try {
            return e.getResponse().readEntity(ProblemResponse.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void close(AhemApi api) {
        if (api instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
                return;
            }
        }
    }
}
