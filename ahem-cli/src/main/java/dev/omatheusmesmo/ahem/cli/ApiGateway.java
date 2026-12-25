package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.api.ProblemResponse;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthServerMetadata;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthTokenResponse;
import dev.omatheusmesmo.ahem.cli.Settings.AuthMode;
import dev.omatheusmesmo.ahem.cli.Settings.OAuthSession;
import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.Secret;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Unremovable;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;

@ApplicationScoped
@Unremovable
public class ApiGateway {

    private static final Duration REFRESH_SKEW = Duration.ofSeconds(60);
    private static final String REUSE_DETECTED = "reuse detected";
    private static final String SIGN_IN_AGAIN = "Run ahem auth login to sign in again";
    private static final String UNREADABLE = "The server answered with a body that cannot be read: check the server URL and any proxy in front of the server";
    private static final String NOT_A_PROBLEM = "The answer is not an Ahem error document: check the server URL and any proxy in front of the server";

    private final OAuthClient oauthClient;
    private final Connections connections;
    private final SettingsStore store;
    private final Clock clock;
    private final JqMapper mapper;

    public ApiGateway(OAuthClient oauthClient, Connections connections, SettingsStore store, Clock clock,
            JqMapper mapper) {
        this.oauthClient = oauthClient;
        this.connections = connections;
        this.store = store;
        this.clock = clock;
        this.mapper = mapper;
    }

    public <T> T call(Settings settings, BiFunction<AhemApi, String, T> request) throws CliException {
        ServerConnection connection = connections.open(settings);
        boolean refreshed = false;
        String token = settings.apiKey();
        OAuthSession held = null;
        if (settings.authMode() == AuthMode.OAUTH && settings.oauth() != null) {
            held = storedSession().orElse(settings.oauth());
            token = held.accessToken();
            if (held.refreshToken() != null && (token == null || isExpiringSoon(held.expiresAt()))) {
                token = renew(connection, null);
                refreshed = true;
            }
        }
        try {
            return send(connection, token, request);
        } catch (CliException failure) {
            if (failure.status() == 401
                    && !(failure instanceof ProxyRefusedCliException)
                    && !refreshed
                    && held != null
                    && held.refreshToken() != null) {
                return send(connection, renew(connection, token), request);
            }
            throw failure;
        }
    }

    private <T> T send(ServerConnection connection, String token, BiFunction<AhemApi, String, T> request)
            throws CliException {
        Map<String, Secret> headers = connection.proxyHeaders();
        try {
            return execute(connection, headers, token, request);
        } catch (ProxyRefusedCliException refused) {
            if (!refused.retryable() || !connection.proxy().expire(headers)) {
                throw refused;
            }
            return execute(connection, connection.proxyHeaders(), token, request);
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

    private Optional<OAuthSession> storedSession() {
        return store.read().map(SettingsResolver::oauthSession);
    }

    /**
     * The server revokes the grant when a refresh token is sent twice. The settings of a command keep the tokens it
     * started with, and other commands replace the stored ones, so only the session read under the lock is refreshed,
     * and not at all when its access token is still good.
     *
     * @param rejected the access token the server answered 401 to, or null
     */
    private String renew(ServerConnection connection, String rejected) throws CliException {
        return store.holdingSession(() -> {
            store.requireReadable();
            OAuthSession current = storedSession()
                    .filter(session -> session.refreshToken() != null)
                    .orElseThrow(() -> expired(401));
            String token = current.accessToken();
            if (token != null && !token.equals(rejected) && !isExpiringSoon(current.expiresAt())) {
                return token;
            }
            return refreshAndPersist(connection, current);
        });
    }

    private String refreshAndPersist(ServerConnection connection, OAuthSession session) throws CliException {
        OAuthTokenResponse response;
        try {
            OAuthServerMetadata metadata = oauthClient.discover(connection);
            response = oauthClient.refresh(connection, metadata.tokenEndpoint(), session.clientId(),
                    session.refreshToken());
        } catch (CliException failure) {
            if (failure.exitCode() == CliException.UNREACHABLE || failure instanceof ProxyRefusedCliException
                    || failure instanceof RateLimitedCliException) {
                throw failure;
            }
            throw ended(failure);
        }
        if (response.accessToken() == null || response.accessToken().isBlank()) {
            throw expired(401);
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
        return response.accessToken();
    }

    private static CliException ended(CliException failure) {
        int status = failure.status() == 0 ? 401 : failure.status();
        if (failure.detail() != null && failure.detail().contains(REUSE_DETECTED)) {
            return new CliException(CliException.AUTHENTICATION, status, "OAuth session revoked",
                    "The server revoked the grant because a refresh token was used twice. " + SIGN_IN_AGAIN);
        }
        return expired(status);
    }

    private static CliException expired(int status) {
        return new CliException(CliException.AUTHENTICATION, status, "OAuth session expired", SIGN_IN_AGAIN);
    }

    private <T> T execute(ServerConnection connection, Map<String, Secret> headers, String token,
            BiFunction<AhemApi, String, T> request) throws CliException {
        String authorization = token == null ? null : "Bearer " + token;
        AhemApi api = QuarkusRestClientBuilder.newBuilder()
                .baseUri(URI.create(connection.server()))
                .followRedirects(false)
                .register(new ProxyClientFilter(connection, headers), Priorities.USER + 100)
                .build(AhemApi.class);
        try {
            return request.apply(api, authorization);
        } catch (WebApplicationException e) {
            throw fromResponse(connection, e);
        } catch (ProcessingException e) {
            ProxyRefusal refusal = ProxyRefusedException.in(e);
            if (refusal != null) {
                throw connection.refused(refusal);
            }
            throw new CliException(CliException.UNREACHABLE, 0, "Server unreachable", connection.server());
        } catch (IllegalArgumentException unreadable) {
            throw new CliException(CliException.FAILURE, 0, "Unreadable answer", UNREADABLE);
        } finally {
            close(api);
        }
    }

    private CliException fromResponse(ServerConnection connection, WebApplicationException e) {
        Response response = e.getResponse();
        int status = response.getStatus();
        int exitCode = status == 401 || status == 403 ? CliException.AUTHENTICATION : CliException.FAILURE;
        String body = readBody(response);
        CompositionProblem blocked = parseBlocked(body);
        if (blocked != null) {
            return new CompositionBlockedException(status, blocked);
        }
        ProblemResponse problem = parseProblem(body);
        Long wait = status == RateLimitedCliException.STATUS
                ? RateLimitedCliException.waitSeconds(response.getHeaderString(HttpHeaders.RETRY_AFTER),
                        clock.instant())
                : null;
        if (problem == null && status == RateLimitedCliException.STATUS) {
            return RateLimitedCliException.inFrontOfAhem(wait);
        }
        if (problem == null) {
            boolean html = ProxyRefusal.isHtml(response.getHeaderString(HttpHeaders.CONTENT_TYPE))
                    || body.stripLeading().startsWith("<");
            String detail = html ? "The server answered with an HTML page" : body.isBlank() ? null : NOT_A_PROBLEM;
            return new CliException(exitCode, status, response.getStatusInfo().getReasonPhrase(), detail, null);
        }
        String title = connection.proxy().redact(problem.title());
        String detail = connection.proxy().redact(detailOf(problem));
        if (status == RateLimitedCliException.STATUS) {
            return RateLimitedCliException.byAhem(title, detail, problem.instance(), problem.errorId(), wait);
        }
        if (StepUpRequiredCliException.PROBLEM_TYPE.equals(problem.type())) {
            return new StepUpRequiredCliException(status, title, detail, problem.instance(),
                    problem.errorId());
        }
        return new CliException(exitCode, status, title, detail, problem.instance(), problem.errorId());
    }

    private static String readBody(Response response) {
        try {
            String body = response.readEntity(String.class);
            return body == null ? "" : body;
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private CompositionProblem parseBlocked(String body) {
        if (body.isBlank()) {
            return null;
        }
        try {
            CompositionProblem problem = mapper.fromJson(body, CompositionProblem.class);
            return problem == null || problem.findings() == null || problem.refused() == null ? null : problem;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private ProblemResponse parseProblem(String body) {
        if (body.isBlank()) {
            return null;
        }
        try {
            ProblemResponse problem = mapper.fromJson(body, ProblemResponse.class);
            return problem == null || problem.title() == null && problem.detail() == null ? null : problem;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static String detailOf(ProblemResponse problem) {
        if (problem.violations() == null || problem.violations().isEmpty()) {
            return problem.detail();
        }
        String violations = problem.violations().stream()
                .map(violation -> violation.field() + ": " + violation.message())
                .collect(Collectors.joining("; "));
        return problem.detail() == null ? violations : problem.detail() + " (" + violations + ")";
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
