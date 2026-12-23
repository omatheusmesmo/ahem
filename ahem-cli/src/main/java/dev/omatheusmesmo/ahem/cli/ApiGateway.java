package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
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
        if (settings.authMode() == AuthMode.OAUTH && settings.oauth() != null) {
            OAuthSession session = settings.oauth();
            if (session.refreshToken() != null && (token == null || isExpiringSoon(session.expiresAt()))) {
                token = refreshAndPersist(connection, session).accessToken();
                refreshed = true;
            }
        }
        try {
            return send(connection, token, request);
        } catch (CliException failure) {
            if (failure.status() == 401
                    && !(failure instanceof ProxyRefusedCliException)
                    && !refreshed
                    && settings.authMode() == AuthMode.OAUTH
                    && settings.oauth() != null
                    && settings.oauth().refreshToken() != null) {
                String renewed = refreshAndPersist(connection, settings.oauth()).accessToken();
                return send(connection, renewed, request);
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

    private OAuthTokenResponse refreshAndPersist(ServerConnection connection, OAuthSession session)
            throws CliException {
        OAuthTokenResponse response;
        try {
            OAuthServerMetadata metadata = oauthClient.discover(connection);
            response = oauthClient.refresh(connection, metadata.tokenEndpoint(), session.clientId(),
                    session.refreshToken());
        } catch (CliException failure) {
            if (failure.exitCode() == CliException.UNREACHABLE || failure instanceof ProxyRefusedCliException) {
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
        if (problem == null) {
            boolean html = ProxyRefusal.isHtml(response.getHeaderString(HttpHeaders.CONTENT_TYPE))
                    || body.stripLeading().startsWith("<");
            String detail = html ? "The server answered with an HTML page" : body.isBlank() ? null : NOT_A_PROBLEM;
            return new CliException(exitCode, status, response.getStatusInfo().getReasonPhrase(), detail, null);
        }
        String title = connection.proxy().redact(problem.title());
        String detail = connection.proxy().redact(detailOf(problem));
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
