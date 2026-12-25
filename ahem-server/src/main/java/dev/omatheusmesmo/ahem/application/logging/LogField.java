package dev.omatheusmesmo.ahem.application.logging;

/**
 * Names of the context fields of a log event. In JSON output they are the keys of the {@code mdc} object. They are a
 * contract with whoever searches the logs, listed in docs/content/docs/self-hosting/logging.md: add names, do not
 * rename them.
 */
public final class LogField {

    public static final String EVENT = "event";
    public static final String REQUEST_ID = "requestId";
    public static final String TRACE_ID = "traceId";
    public static final String SPAN_ID = "spanId";
    public static final String USER_ID = "userId";
    public static final String CREDENTIAL = "credential";
    public static final String CLIENT_ADDRESS = "clientAddress";
    public static final String METHOD = "method";
    public static final String PATH = "path";
    public static final String STATUS = "status";
    public static final String DURATION_MS = "durationMs";
    public static final String ABORTED = "aborted";
    public static final String REASON = "reason";
    public static final String VIOLATIONS = "violations";
    public static final String PROBLEM_TYPE = "problemType";

    public static final String PUBLICATION_ID = "publicationId";
    public static final String ACCOUNT_ID = "accountId";
    public static final String OWNER_ID = "ownerId";
    public static final String NETWORK = "network";
    public static final String STEP = "step";
    public static final String STEP_POSITION = "stepPosition";
    public static final String ATTEMPT = "attempt";
    public static final String OUTCOME = "outcome";
    public static final String NEXT_ATTEMPT_AT = "nextAttemptAt";
    public static final String FROM_STATUS = "fromStatus";
    public static final String TO_STATUS = "toStatus";
    public static final String JOB = "job";
    public static final String RUN_ID = "runId";
    public static final String WORKER_ID = "workerId";
    public static final String CLAIMED = "claimed";
    public static final String CHECKPOINT_HOURS = "checkpointHours";
    public static final String STATE = "state";
    public static final String CREDENTIAL_KIND = "credentialKind";
    public static final String KEY_PROVIDER = "keyProvider";
    public static final String KEY_VERSION = "keyVersion";
    public static final String CREDENTIALS = "credentials";
    public static final String TOTP_SECRETS = "totpSecrets";
    public static final String REMAINING = "remaining";

    public static final String MEDIA_ID = "mediaId";
    public static final String HOST = "host";
    public static final String RATE_LIMIT = "rateLimit";
    public static final String PROVIDER_REQUEST_ID = "providerRequestId";

    private LogField() {
    }
}
