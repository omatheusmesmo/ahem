package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.net.URI;

import io.quarkiverse.httpproblem.HttpProblem;

/**
 * Every problem type of Ahem other than {@code about:blank}. A type URI, once released, keeps its
 * meaning. The documentation page {@code docs/content/docs/reference/problems.md} lists the same
 * entries, and a test compares the two.
 */
public enum ProblemType {

    CALENDAR_RULE_VIOLATED("calendar-rule-violated", 409, "Calendar rule violated"),
    COMPOSITION_REFUSED("composition-refused", 422, "Composition refused"),
    CONCURRENT_UPDATE("concurrent-update", 409, "Changed by someone else"),
    CSRF_TOKEN_INVALID("csrf-token-invalid", 403, "Form out of date"),
    DUPLICATE_RESOURCE("duplicate-resource", 409, "Already exists"),
    ILLEGAL_STATUS_TRANSITION("illegal-status-transition", 409, "Status change not allowed"),
    INVALID_REQUEST("invalid-request", 400, "Invalid request"),
    KEY_PROVIDER_UNAVAILABLE("key-provider-unavailable", 503, "Key provider unavailable"),
    LAST_INSTANCE_ADMIN("last-instance-admin", 409, "Last instance admin"),
    LOCKDOWN_ACTIVE("lockdown-active", 409, "Lock down in effect"),
    MEDIA_IN_USE("media-in-use", 409, "Media in use"),
    MEDIA_LINK_NOT_FOUND("media-link-not-found", 404, "Not Found"),
    METRICS_UNAVAILABLE("metrics-unavailable", 503, "Metrics temporarily unavailable"),
    NETWORK_NOT_CONFIGURED("network-not-configured", 422, "Network not configured"),
    OAUTH_CALLBACK_FAILED("oauth-callback-failed", 400, "Account connection failed"),
    OAUTH_PROVIDER_ERROR("oauth-provider-error", 502, "Network sign-in failed"),
    PASSWORD_CHECK_BUSY("password-check-busy", 429, "Password check busy"),
    PRECONDITION_FAILED("precondition-failed", 412, "Precondition failed"),
    PROXY_ASSERTION_REFUSED("proxy-assertion-refused", 403, "Proxy assertion refused"),
    PROXY_ASSERTION_UNAVAILABLE("proxy-assertion-unavailable", 503, "Proxy assertion cannot be verified"),
    RESOURCE_NOT_FOUND("resource-not-found", 404, "Resource not found"),
    RULE_VIOLATED("rule-violated", 422, "Business rule violated"),
    SECOND_FACTOR_REQUIRED("second-factor-required", 403, "Second factor required"),
    STEP_UP_REQUIRED("step-up-required", 403, "Step-up authentication required"),
    UNSUPPORTED_MEDIA_FILE("unsupported-media-file", 415, "Unsupported media file"),
    UPLOAD_LENGTH_MISMATCH("upload-length-mismatch", 400, "Upload length mismatch"),
    UPLOAD_TOO_LARGE("upload-too-large", 413, "Upload too large"),
    VAULT_KEY_MISSING("vault-key-missing", 409, "Vault key missing");

    private static final String PREFIX = "urn:ahem:problem:";

    private final URI uri;
    private final int status;
    private final String title;

    ProblemType(String name, int status, String title) {
        this.uri = URI.create(PREFIX + name);
        this.status = status;
        this.title = title;
    }

    public URI uri() {
        return uri;
    }

    public int status() {
        return status;
    }

    public String title() {
        return title;
    }

    public HttpProblem.Builder problem() {
        return HttpProblem.builder().withType(uri).withStatus(status).withTitle(title);
    }
}
