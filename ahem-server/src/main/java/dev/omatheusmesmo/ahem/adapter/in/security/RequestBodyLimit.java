package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides, from the headers alone, whether a request body may be read. A body without a declared length (chunked,
 * or HTTP/2 without Content-Length on a method that carries a body) is refused on every capped route, because its size
 * cannot be checked before it is buffered. Transfer-Encoding overrides Content-Length, as RFC 9112 requires.
 */
final class RequestBodyLimit {

    static final String MEDIA_UPLOAD_PATH = "/api/v1/media";

    private static final String POST = "POST";
    private static final String PUT = "PUT";
    private static final Pattern TICKET_UPLOAD_PATH = Pattern.compile("/public/uploads/[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
    private static final Set<String> BODY_METHODS = Set.of("POST", "PUT", "PATCH");

    private RequestBodyLimit() {
    }

    record Refusal(int status, String title, String detail) {
    }

    static Optional<Refusal> check(String method, String path, String contentLength, boolean transferEncoding,
            boolean http2, long limit) {
        if (isMediaUpload(method, path)) {
            return Optional.empty();
        }
        if (transferEncoding) {
            return Optional.of(chunkedRefusal(limit));
        }
        if (contentLength == null) {
            return http2 && BODY_METHODS.contains(method) ? Optional.of(chunkedRefusal(limit)) : Optional.empty();
        }
        long length;
        try {
            length = Long.parseLong(contentLength.strip());
        } catch (NumberFormatException malformed) {
            return Optional.of(malformedLength());
        }
        if (length > limit) {
            return Optional.of(tooLarge(limit));
        }
        return Optional.empty();
    }

    /**
     * A media upload keeps the large limit of the server. Quarkus would refuse a larger one with an empty
     * body, so it is refused here first.
     */
    static Optional<Refusal> checkUpload(String method, String path, String contentLength, long uploadLimit) {
        if (!isMediaUpload(method, path) || contentLength == null) {
            return Optional.empty();
        }
        try {
            if (Long.parseLong(contentLength.strip()) <= uploadLimit) {
                return Optional.empty();
            }
        } catch (NumberFormatException malformed) {
            return Optional.of(malformedLength());
        }
        return Optional.of(new Refusal(413, "Payload Too Large", "The media upload is larger than the " + uploadLimit
                + "-byte limit of this server. Send a smaller file."));
    }

    /**
     * The path of a ticket upload is matched whole and in the shape of a ticket, so that a path that routes
     * elsewhere after normalization never gets the large limit.
     */
    private static boolean isMediaUpload(String method, String path) {
        if (POST.equals(method)) {
            return MEDIA_UPLOAD_PATH.equals(path);
        }
        return PUT.equals(method) && TICKET_UPLOAD_PATH.matcher(path).matches();
    }

    private static Refusal malformedLength() {
        return new Refusal(400, "Bad Request",
                "The Content-Length header must be a number of bytes. Send the exact size of the body.");
    }

    private static Refusal tooLarge(long limit) {
        return new Refusal(413, "Payload Too Large", "The request body is larger than the " + limit
                + "-byte limit for this route. Send at most " + limit + " bytes, or upload media with"
                + " POST /api/v1/media, which accepts larger files.");
    }

    private static Refusal chunkedRefusal(long limit) {
        return new Refusal(413, "Payload Too Large", "This route does not accept a chunked request body, or a body"
                + " without a Content-Length header, because its size cannot be checked before it is read. Send a"
                + " Content-Length of at most " + limit + " bytes, or upload media with POST /api/v1/media.");
    }
}
