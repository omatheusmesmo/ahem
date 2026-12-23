package dev.omatheusmesmo.ahem.support;

import java.util.regex.Pattern;

/**
 * Helpers for assertions on problem documents.
 */
public final class Problems {

    private static final Pattern ERROR_ID = Pattern.compile("\"errorId\":\"[0-9a-f-]{36}\"");

    private static final Pattern PAGE_ERROR_ID = Pattern.compile("errorId: <code>[0-9a-f-]{36}</code>");

    private Problems() {
    }

    /**
     * The body without its error id, which differs on every request, to compare two answers. It covers the
     * problem document and the web UI error page.
     */
    public static String withoutErrorId(String body) {
        return PAGE_ERROR_ID.matcher(ERROR_ID.matcher(body).replaceAll("\"errorId\":\"ID\""))
                .replaceAll("errorId: <code>ID</code>");
    }
}
