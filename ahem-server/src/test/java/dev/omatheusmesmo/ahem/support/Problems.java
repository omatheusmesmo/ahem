package dev.omatheusmesmo.ahem.support;

import java.util.regex.Pattern;

/**
 * Helpers for assertions on problem documents.
 */
public final class Problems {

    private static final Pattern ERROR_ID = Pattern.compile("\"errorId\":\"[0-9a-f-]{36}\"");

    private Problems() {
    }

    /**
     * The body without its error id, which differs on every request, to compare two answers.
     */
    public static String withoutErrorId(String body) {
        return ERROR_ID.matcher(body).replaceAll("\"errorId\":\"ID\"");
    }
}
