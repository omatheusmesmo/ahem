package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.net.URI;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The problem document of an answer written outside a REST resource, where no exception mapper runs.
 */
@JqMapped
@RegisterForReflection
public record ProblemDocument(String type, String title, int status, String detail, String instance,
        String errorId) {

    public static final URI ABOUT_BLANK = URI.create("about:blank");

    /**
     * Logs the failure and gives the document the id of the request, under which it was logged.
     */
    public static ProblemDocument logged(URI type, String title, int status, String detail, String path,
            Throwable cause) {
        String errorId = ProblemLog.write(status, type.toString(), path, detail == null ? title : detail, null, cause);
        return new ProblemDocument(type.toString(), title, status, detail, path, errorId);
    }

    public static ProblemDocument logged(ProblemType type, String detail, String path) {
        return logged(type.uri(), type.title(), type.status(), detail, path, null);
    }
}
