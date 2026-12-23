package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Body of every error response, served as {@code application/problem+json} (RFC 9457).
 *
 * @param type URI of the problem type, {@code about:blank} when the status code says it all
 * @param title short summary of the problem type
 * @param status HTTP status code
 * @param detail explanation of this occurrence, may be absent
 * @param instance path of the request that failed
 * @param violations failed constraints, present only for validation failures
 * @param errorId id of the request, also in its {@code X-Request-Id} header and in the server log
 */
public record ProblemResponse(String type, String title, int status, String detail, String instance,
        List<ProblemViolation> violations, String errorId) {
}
