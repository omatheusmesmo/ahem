package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.media.MediaUploads;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.Future;
import io.vertx.ext.web.RoutingContext;

/**
 * Enforces the rate limits of the anonymous and credential-checking surfaces. The limits that must hold
 * before a password hash, a database lookup or a body read run before authentication. The per-credential
 * limit of authenticated API traffic runs after authentication and before authorization.
 */
@ApplicationScoped
public class RateLimitFilter {

    static final int PRE_AUTHENTICATION_PRIORITY = 1000;
    static final int POST_AUTHENTICATION_PRIORITY = 150;

    private static final String GET = "GET";
    private static final String POST = "POST";
    private static final String UI_LOGIN_SUBMIT = "/ui/j_security_check";
    private static final String UI_TOTP_SUBMIT = "/ui/login/totp";
    private static final String UI_INVITATION = "/ui/invitation";
    private static final String UI_INVITATION_CONFIRM = "/ui/invitation/confirm";
    private static final String UI_LOGIN_PREFIX = "/ui/login";
    private static final String UI_SESSION_EXPIRED = "/ui/session-expired";
    private static final String OAUTH_TOKEN_PATH = "/oauth/token";
    private static final String OAUTH_REVOKE_PATH = "/oauth/revoke";
    private static final String OAUTH_DEVICE_PATH = "/oauth/device_authorization";
    private static final String OAUTH_REGISTER_PATH = "/oauth/register";
    private static final String OAUTH_CALLBACK_PREFIX = "/oauth/callback/";
    private static final String PUBLIC_MEDIA_PREFIX = "/public/media/";
    private static final String PUBLIC_UPLOADS_PREFIX = "/public/uploads/";
    private static final String UI_PREFIX = "/ui/";
    private static final String API_PREFIX = "/api/";
    private static final String GUARDED = "ahem.rate-limit.unauthorized-guarded";
    private static final String REFUSED = "ahem.rate-limit.unauthorized-refused";

    private final RateLimitService limits;
    private final RateLimitResponseWriter writer;
    private final PublicMediaLinks mediaLinks;
    private final MediaUploads uploads;

    @Inject
    RateLimitFilter(RateLimitService limits, RateLimitResponseWriter writer, PublicMediaLinks mediaLinks,
            MediaUploads uploads) {
        this.uploads = uploads;
        this.limits = limits;
        this.writer = writer;
        this.mediaLinks = mediaLinks;
    }

    void register(@Observes Filters filters) {
        filters.register(this::beforeAuthentication, PRE_AUTHENTICATION_PRIORITY);
        filters.register(this::afterAuthentication, POST_AUTHENTICATION_PRIORITY);
    }

    private void beforeAuthentication(RoutingContext context) {
        String path = context.normalizedPath();
        if (!limits.enabled()) {
            context.next();
            return;
        }
        String method = context.request().method().name();
        String address = ClientAddressPrefixResolver.groupedKey(ClientAddressResolver.resolve(context.request()));
        if (POST.equals(method) && isCredentialSubmission(path)) {
            enforce(context, RateLimitBuckets.UI_LOGIN, address, RateLimitBuckets.UI_LOGIN_INSTANCE);
        } else if (GET.equals(method) && isAnonymousUiPage(path)) {
            enforce(context, RateLimitBuckets.UI_ANONYMOUS, address, null);
        } else if (POST.equals(method) && OAUTH_TOKEN_PATH.equals(path)) {
            enforce(context, RateLimitBuckets.OAUTH_TOKEN, address, RateLimitBuckets.OAUTH_TOKEN_INSTANCE);
        } else if (POST.equals(method) && OAUTH_DEVICE_PATH.equals(path)) {
            enforce(context, RateLimitBuckets.OAUTH_DEVICE, address, RateLimitBuckets.OAUTH_DEVICE_INSTANCE);
        } else if (POST.equals(method) && OAUTH_REVOKE_PATH.equals(path)) {
            enforce(context, RateLimitBuckets.OAUTH_REVOKE, address, RateLimitBuckets.OAUTH_REVOKE_INSTANCE);
        } else if (POST.equals(method) && OAUTH_REGISTER_PATH.equals(path)) {
            enforce(context, RateLimitBuckets.OAUTH_REGISTER, address, RateLimitBuckets.OAUTH_REGISTER_INSTANCE);
        } else if (GET.equals(method) && path.startsWith(OAUTH_CALLBACK_PREFIX)) {
            enforceInstance(context, RateLimitBuckets.OAUTH_CALLBACK_INSTANCE);
        } else if (isInvalidCapabilityUrl(path)) {
            enforce(context, RateLimitBuckets.PUBLIC_MEDIA_INVALID, address,
                    RateLimitBuckets.PUBLIC_MEDIA_INVALID_INSTANCE);
        } else if (isApiPath(path)) {
            guardUnauthorized(context, address);
        } else {
            context.next();
        }
    }

    private void afterAuthentication(RoutingContext context) {
        if (!limits.enabled() || !context.normalizedPath().startsWith(API_PREFIX)) {
            context.next();
            return;
        }
        String credential = ApiCredentialResolver.resolve(context);
        if (ApiCredentialResolver.UNKNOWN.equals(credential)) {
            context.next();
            return;
        }
        enforce(context, RateLimitBuckets.API_AUTHENTICATED, credential,
                RateLimitBuckets.API_AUTHENTICATED_INSTANCE);
    }

    /**
     * Refuses an address that has used up its unauthorized responses before any credential is looked up, and
     * counts the 401 responses that this request produces.
     * <p>
     * The whole-instance budget does not refuse up front: a few addresses sending bad tokens could keep it empty
     * and shut out the valid keys of everyone. A request goes on to authentication, and only one that would end in
     * 401 is answered with the 429 instead ({@link #refuseUnauthorized}). An invalid credential then costs one
     * SHA-256 and one indexed lookup, never a password hash, and still counts against its address, which is
     * refused before authentication once its own budget is used up.
     */
    private void guardUnauthorized(RoutingContext context, String address) {
        long wait = limits.waitIfExhausted(RateLimitBuckets.API_401, address);
        if (wait > 0) {
            refuse(context, RateLimitBuckets.API_401, wait);
            return;
        }
        context.put(GUARDED, Boolean.TRUE);
        context.addEndHandler(ignored -> countUnauthorized(context, address));
        context.next();
    }

    /**
     * Answers the request with the 429 refusal in place of the 401 challenge when the whole-instance budget of
     * 401 responses is used up.
     *
     * @return the writing of the refusal, which can end after an audit row is stored on a worker thread, or empty
     *         when the challenge has to be written
     */
    Optional<Future<Void>> refuseUnauthorized(RoutingContext context) {
        if (context.get(GUARDED) == null) {
            return Optional.empty();
        }
        long wait = limits.waitIfExhausted(RateLimitBuckets.API_401_INSTANCE, RateLimitBuckets.INSTANCE_KEY);
        if (wait == 0) {
            return Optional.empty();
        }
        context.put(REFUSED, Boolean.TRUE);
        return Optional.of(refuse(context, RateLimitBuckets.API_401, wait));
    }

    private void countUnauthorized(RoutingContext context, String address) {
        if (context.response().getStatusCode() == 401 || context.get(REFUSED) != null) {
            limits.consume(RateLimitBuckets.API_401, address);
            limits.consume(RateLimitBuckets.API_401_INSTANCE, RateLimitBuckets.INSTANCE_KEY);
        }
    }

    private void enforce(RoutingContext context, String bucket, String key, String instanceBucket) {
        long wait = limits.consume(bucket, key);
        String refused = bucket;
        if (wait == 0 && instanceBucket != null) {
            wait = limits.consume(instanceBucket, RateLimitBuckets.INSTANCE_KEY);
            refused = instanceBucket;
        }
        if (wait > 0) {
            refuse(context, refused, wait);
        } else {
            context.next();
        }
    }

    /**
     * Takes one token from a whole-instance bucket. The per-address counterpart of an anonymous surface stays on
     * its own annotation, so the instance limit is never reset by rotating addresses.
     */
    private void enforceInstance(RoutingContext context, String instanceBucket) {
        long wait = limits.consume(instanceBucket, RateLimitBuckets.INSTANCE_KEY);
        if (wait > 0) {
            refuse(context, instanceBucket, wait);
        } else {
            context.next();
        }
    }

    /**
     * Answers a refusal. When this refusal is the one to audit in its window, the audit row is written on a
     * worker thread first, because it needs a transaction, and the 429 is sent after the row is written. The
     * response is written back on the event loop.
     */
    private Future<Void> refuse(RoutingContext context, String bucket, long retryAfterSeconds) {
        String actorType = context.normalizedPath().startsWith(UI_PREFIX) ? "web" : "api";
        String address = ClientAddressResolver.resolve(context.request());
        RateLimitService.RefusalAudit decision = limits.claimAuditWindow(bucket, address);
        if (decision == RateLimitService.RefusalAudit.NONE) {
            writer.reject(context, bucket, retryAfterSeconds);
            return Future.succeededFuture();
        }
        return context.vertx().executeBlocking(() -> {
            limits.recordRefusal(decision, bucket, "anonymous", actorType, address);
            return null;
        }).transform(ignored -> {
            writer.reject(context, bucket, retryAfterSeconds);
            return Future.succeededFuture();
        });
    }

    private boolean isInvalidCapabilityUrl(String path) {
        if (path.startsWith(PUBLIC_MEDIA_PREFIX)) {
            return !mediaLinks.isValid(mediaToken(path));
        }
        return path.startsWith(PUBLIC_UPLOADS_PREFIX)
                && !uploads.isValid(path.substring(PUBLIC_UPLOADS_PREFIX.length()));
    }

    private static boolean isAnonymousUiPage(String path) {
        return path.startsWith(UI_LOGIN_PREFIX) || UI_SESSION_EXPIRED.equals(path) || UI_INVITATION.equals(path);
    }

    private static boolean isCredentialSubmission(String path) {
        return UI_LOGIN_SUBMIT.equals(path) || UI_TOTP_SUBMIT.equals(path) || UI_INVITATION.equals(path)
                || UI_INVITATION_CONFIRM.equals(path);
    }

    private static boolean isApiPath(String path) {
        return "/api".equals(path) || path.startsWith(API_PREFIX)
                || "/mcp".equals(path) || path.startsWith("/mcp/")
                || "/q/openapi".equals(path);
    }

    private static String mediaToken(String path) {
        String rest = path.substring(PUBLIC_MEDIA_PREFIX.length());
        int slash = rest.indexOf('/');
        return slash < 0 ? rest : rest.substring(0, slash);
    }
}
