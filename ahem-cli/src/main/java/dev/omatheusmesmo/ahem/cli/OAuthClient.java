package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.api.ProblemResponse;
import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.Secret;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class OAuthClient {

    private static final String METADATA_PATH = "/.well-known/oauth-authorization-server";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final JqMapper mapper;
    private final HttpClient http;
    private final SecureRandom random;
    private final Clock clock;

    public OAuthClient(JqMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
        this.http = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.random = new SecureRandom();
    }

    public String generateCodeVerifier() {
        return randomBase64Url(48);
    }

    public String generateState() {
        return randomBase64Url(24);
    }

    public static String computeCodeChallenge(String verifier) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha256.digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    public String buildAuthorizationUrl(
            String authorizationEndpoint,
            String clientId,
            String redirectUri,
            String state,
            String codeChallenge,
            String scope) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("response_type", "code");
        params.put("client_id", clientId);
        params.put("redirect_uri", redirectUri);
        params.put("state", state);
        params.put("code_challenge", codeChallenge);
        params.put("code_challenge_method", "S256");
        if (scope != null && !scope.isBlank()) {
            params.put("scope", scope);
        }
        String separator = authorizationEndpoint.contains("?") ? "&" : "?";
        return authorizationEndpoint + separator + encodeForm(params);
    }

    public OAuthServerMetadata discover(ServerConnection connection) throws CliException {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(stripTrailingSlash(connection.server()) + METADATA_PATH))
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        HttpResponse<String> response = send(connection, request, connection.server());
        if (response.statusCode() != 200) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "OAuth discovery failed", "Server did not return OAuth 2.1 metadata at " + METADATA_PATH);
        }
        try {
            return Objects.requireNonNull(mapper.fromJson(response.body(), OAuthServerMetadata.class));
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "Invalid OAuth metadata", "Could not parse server authorization metadata");
        }
    }

    public ClientRegistrationResponse register(ServerConnection connection, String registrationEndpoint,
            String clientName, String redirectUri) throws CliException {
        String body = mapper.toJson(new ClientRegistrationRequest(clientName, List.of(redirectUri), "none"));
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(registrationEndpoint))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        HttpResponse<String> response = send(connection, request, registrationEndpoint);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw oauthError(response, CliException.FAILURE, "Client registration failed");
        }
        try {
            return Objects.requireNonNull(mapper.fromJson(response.body(), ClientRegistrationResponse.class));
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "Invalid registration response", "Could not parse client registration response");
        }
    }

    public OAuthTokenResponse exchangeCode(
            ServerConnection connection,
            String tokenEndpoint,
            String clientId,
            String code,
            String redirectUri,
            String codeVerifier) throws CliException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("client_id", clientId);
        form.put("code", code);
        form.put("redirect_uri", redirectUri);
        form.put("code_verifier", codeVerifier);
        return postToken(connection, tokenEndpoint, form);
    }

    public OAuthTokenResponse refresh(ServerConnection connection, String tokenEndpoint, String clientId,
            String refreshToken) throws CliException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        if (clientId != null && !clientId.isBlank()) {
            form.put("client_id", clientId);
        }
        return postToken(connection, tokenEndpoint, form);
    }

    public DeviceCodeResponse requestDeviceCode(ServerConnection connection, String deviceAuthorizationEndpoint,
            String clientId, String scope) throws CliException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", clientId);
        form.put("scope", scope);
        HttpResponse<String> response = postForm(connection, deviceAuthorizationEndpoint, form);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw oauthError(response, CliException.FAILURE, "Device sign-in failed");
        }
        try {
            return Objects.requireNonNull(mapper.fromJson(response.body(), DeviceCodeResponse.class));
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "Invalid device authorization response", "Could not parse the server response");
        }
    }

    /** One poll of a device sign-in: the tokens, or the OAuth error code that says why there are none yet. */
    public DevicePoll pollDevice(ServerConnection connection, String tokenEndpoint, String clientId,
            String deviceCode) throws CliException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
        form.put("client_id", clientId);
        form.put("device_code", deviceCode);
        HttpResponse<String> response = postForm(connection, tokenEndpoint, form);
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return new DevicePoll(tokens(response), null, null);
        }
        OAuthErrorPayload error = parseOAuthError(response.body())
                .orElseThrow(() -> problemError(response, CliException.AUTHENTICATION, "OAuth token request failed"));
        return new DevicePoll(null, error.error(), error.errorDescription());
    }

    public boolean revoke(ServerConnection connection, String revocationEndpoint, String clientId, String token) {
        if (revocationEndpoint == null || revocationEndpoint.isBlank() || token == null || token.isBlank()) {
            return false;
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("token", token);
        if (clientId != null && !clientId.isBlank()) {
            form.put("client_id", clientId);
        }
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(revocationEndpoint))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encodeForm(form), StandardCharsets.UTF_8));
        try {
            HttpResponse<String> response = send(connection, request, revocationEndpoint);
            return response.statusCode() >= 200 && response.statusCode() < 300;
        } catch (CliException | IllegalArgumentException unreachable) {
            return false;
        }
    }

    private OAuthTokenResponse postToken(ServerConnection connection, String tokenEndpoint,
            Map<String, String> form) throws CliException {
        HttpResponse<String> response = postForm(connection, tokenEndpoint, form);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw oauthError(response, CliException.AUTHENTICATION, "OAuth token request failed");
        }
        return tokens(response);
    }

    private HttpResponse<String> postForm(ServerConnection connection, String endpoint, Map<String, String> form)
            throws CliException {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(encodeForm(form), StandardCharsets.UTF_8));
        return send(connection, request, endpoint);
    }

    private OAuthTokenResponse tokens(HttpResponse<String> response) throws CliException {
        try {
            return Objects.requireNonNull(mapper.fromJson(response.body(), OAuthTokenResponse.class));
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.AUTHENTICATION, response.statusCode(),
                    "Invalid token response", "Could not parse OAuth token response");
        }
    }

    private HttpResponse<String> send(ServerConnection connection, HttpRequest.Builder builder, String target)
            throws CliException {
        URI uri = builder.build().uri();
        Map<String, Secret> headers = connection.proxyHeadersFor(uri);
        HttpResponse<String> response = transmit(connection, builder, headers, target);
        Optional<ProxyRefusal> refusal = refusalOf(response);
        if (refusal.isPresent() && refusal.get().retryable() && !headers.isEmpty()
                && connection.proxy().expire(headers)) {
            response = transmit(connection, builder, connection.proxyHeadersFor(uri), target);
            refusal = refusalOf(response);
        }
        if (refusal.isPresent()) {
            throw connection.refused(refusal.get());
        }
        if (response.statusCode() == RateLimitedCliException.STATUS) {
            throw rateLimited(response);
        }
        return response;
    }

    private HttpResponse<String> transmit(ServerConnection connection, HttpRequest.Builder builder,
            Map<String, Secret> headers, String target) throws CliException {
        HttpRequest.Builder attempt = builder.copy();
        headers.forEach((name, value) -> attempt.header(name, value.reveal()));
        HttpRequest request = attempt.build();
        connection.traceRequest(request.method(), request.uri(), headers.keySet());
        try {
            HttpResponse<String> response = http.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            connection.traceResponse(response.statusCode());
            return response;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CliException(CliException.FAILURE, 0, "Request interrupted", target);
        } catch (IOException unreachable) {
            throw new CliException(CliException.UNREACHABLE, 0, "Server unreachable", target);
        }
    }

    private static Optional<ProxyRefusal> refusalOf(HttpResponse<String> response) {
        return ProxyRefusal.detect(response.statusCode(),
                response.headers().firstValue("Content-Type").orElse(null),
                response.headers().firstValue("Location").orElse(null), true);
    }

    private CliException oauthError(HttpResponse<String> response, int exitCode, String defaultTitle) {
        return parseOAuthError(response.body())
                .map(error -> {
                    String detail = error.errorDescription() == null || error.errorDescription().isBlank()
                            ? error.error()
                            : error.errorDescription();
                    return new CliException(exitCode, response.statusCode(), defaultTitle, detail);
                })
                .orElseGet(() -> problemError(response, exitCode, defaultTitle));
    }

    private Optional<OAuthErrorPayload> parseOAuthError(String body) {
        try {
            return Optional.ofNullable(mapper.fromJson(body, OAuthErrorPayload.class))
                    .filter(error -> error.error() != null);
        } catch (RuntimeException notAnOAuthError) {
            return Optional.empty();
        }
    }

    private CliException problemError(HttpResponse<String> response, int exitCode, String defaultTitle) {
        return parseProblem(response.body())
                .map(problem -> new CliException(exitCode, response.statusCode(),
                        problem.title() == null ? defaultTitle : problem.title(), ApiGateway.detailOf(problem),
                        problem.instance(), problem.errorId()))
                .orElseGet(() -> new CliException(exitCode, response.statusCode(), defaultTitle,
                        "HTTP " + response.statusCode()));
    }

    private CliException rateLimited(HttpResponse<String> response) {
        Long wait = RateLimitedCliException.waitSeconds(response.headers().firstValue("Retry-After").orElse(null),
                clock.instant());
        return parseProblem(response.body())
                .map(problem -> RateLimitedCliException.byAhem(problem.title(), ApiGateway.detailOf(problem),
                        problem.instance(), problem.errorId(), wait))
                .orElseGet(() -> RateLimitedCliException.inFrontOfAhem(wait));
    }

    private Optional<ProblemResponse> parseProblem(String body) {
        try {
            return Optional.ofNullable(mapper.fromJson(body, ProblemResponse.class))
                    .filter(problem -> problem.title() != null || problem.detail() != null);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private String randomBase64Url(int byteLength) {
        byte[] bytes = new byte[byteLength];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String encodeForm(Map<String, String> values) {
        return values.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)
                        + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @JqMapped
    public record OAuthServerMetadata(
            String issuer,
            @JqName("authorization_endpoint") String authorizationEndpoint,
            @JqName("token_endpoint") String tokenEndpoint,
            @JqName("registration_endpoint") String registrationEndpoint,
            @JqName("revocation_endpoint") String revocationEndpoint,
            @JqName("device_authorization_endpoint") String deviceAuthorizationEndpoint) {
    }

    @JqMapped
    public record ClientRegistrationRequest(
            @JqName("client_name") String clientName,
            @JqName("redirect_uris") List<String> redirectUris,
            @JqName("token_endpoint_auth_method") String tokenEndpointAuthMethod) {
    }

    @JqMapped
    public record ClientRegistrationResponse(
            @JqName("client_id") String clientId,
            @JqName("client_name") String clientName) {
    }

    @JqMapped
    public record OAuthTokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("refresh_token") String refreshToken,
            @JqName("token_type") String tokenType,
            @JqName("expires_in") Long expiresIn,
            String scope) {
    }

    @JqMapped
    public record DeviceCodeResponse(
            @JqName("device_code") String deviceCode,
            @JqName("user_code") String userCode,
            @JqName("verification_uri") String verificationUri,
            @JqName("expires_in") long expiresIn,
            Long interval) {

        @Override
        public String toString() {
            return "DeviceCodeResponse[expiresIn=" + expiresIn + "]";
        }
    }

    public record DevicePoll(OAuthTokenResponse tokens, String error, String description) {
    }

    @JqMapped
    public record OAuthErrorPayload(String error, @JqName("error_description") String errorDescription) {
    }
}
