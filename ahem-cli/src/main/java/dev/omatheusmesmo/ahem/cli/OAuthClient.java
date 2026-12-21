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
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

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

    public OAuthClient(JqMapper mapper) {
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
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

    public OAuthServerMetadata discover(String server) throws CliException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(stripTrailingSlash(server) + METADATA_PATH))
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = send(request, server);
        if (response.statusCode() != 200) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "OAuth discovery failed", "Server did not return OAuth 2.1 metadata at " + METADATA_PATH);
        }
        try {
            return mapper.fromJson(response.body(), OAuthServerMetadata.class);
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "Invalid OAuth metadata", "Could not parse server authorization metadata");
        }
    }

    public ClientRegistrationResponse register(String registrationEndpoint, String clientName, String redirectUri)
            throws CliException {
        String body = mapper.toJson(new ClientRegistrationRequest(clientName, List.of(redirectUri), "none"));
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(registrationEndpoint))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request, registrationEndpoint);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw oauthError(response, CliException.FAILURE, "Client registration failed");
        }
        try {
            return mapper.fromJson(response.body(), ClientRegistrationResponse.class);
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.FAILURE, response.statusCode(),
                    "Invalid registration response", "Could not parse client registration response");
        }
    }

    public OAuthTokenResponse exchangeCode(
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
        return postToken(tokenEndpoint, form);
    }

    public OAuthTokenResponse refresh(String tokenEndpoint, String clientId, String refreshToken)
            throws CliException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        if (clientId != null && !clientId.isBlank()) {
            form.put("client_id", clientId);
        }
        return postToken(tokenEndpoint, form);
    }

    public boolean revoke(String revocationEndpoint, String clientId, String token) {
        if (revocationEndpoint == null || revocationEndpoint.isBlank() || token == null || token.isBlank()) {
            return false;
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("token", token);
        if (clientId != null && !clientId.isBlank()) {
            form.put("client_id", clientId);
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(revocationEndpoint))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encodeForm(form), StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() >= 200 && response.statusCode() < 300;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException unreachable) {
            return false;
        }
    }

    private OAuthTokenResponse postToken(String tokenEndpoint, Map<String, String> form) throws CliException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(tokenEndpoint))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(encodeForm(form), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request, tokenEndpoint);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw oauthError(response, CliException.AUTHENTICATION, "OAuth token request failed");
        }
        try {
            return mapper.fromJson(response.body(), OAuthTokenResponse.class);
        } catch (RuntimeException invalid) {
            throw new CliException(CliException.AUTHENTICATION, response.statusCode(),
                    "Invalid token response", "Could not parse OAuth token response");
        }
    }

    private HttpResponse<String> send(HttpRequest request, String target) throws CliException {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CliException(CliException.FAILURE, 0, "Request interrupted", target);
        } catch (IOException unreachable) {
            throw new CliException(CliException.UNREACHABLE, 0, "Server unreachable", target);
        }
    }

    private CliException oauthError(HttpResponse<String> response, int exitCode, String defaultTitle) {
        try {
            OAuthErrorPayload error = mapper.fromJson(response.body(), OAuthErrorPayload.class);
            if (error != null && error.error() != null) {
                String detail = error.errorDescription() == null || error.errorDescription().isBlank()
                        ? error.error()
                        : error.errorDescription();
                return new CliException(exitCode, response.statusCode(), defaultTitle, detail);
            }
        } catch (RuntimeException ignored) {
        }
        return new CliException(exitCode, response.statusCode(), defaultTitle, "HTTP " + response.statusCode());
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
            @JqName("revocation_endpoint") String revocationEndpoint) {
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
    public record OAuthErrorPayload(String error, @JqName("error_description") String errorDescription) {
    }
}
