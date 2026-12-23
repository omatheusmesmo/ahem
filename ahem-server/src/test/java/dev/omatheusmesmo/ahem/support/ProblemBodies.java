package dev.omatheusmesmo.ahem.support;

import java.util.regex.Pattern;

/**
 * Compares problem responses that must not tell two cases apart. The request id is random and differs on every
 * response, so it is replaced by a placeholder.
 */
public final class ProblemBodies {

    private static final Pattern REQUEST_ID = Pattern.compile("\"requestId\":\"[0-9a-f-]{36}\"");

    private ProblemBodies() {
    }

    public static String withoutRequestId(String body) {
        return REQUEST_ID.matcher(body).replaceAll("\"requestId\":\"REQUEST_ID\"");
    }
}
