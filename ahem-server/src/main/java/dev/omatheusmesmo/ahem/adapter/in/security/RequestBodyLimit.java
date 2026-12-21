package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;

/**
 * Decides, from the headers alone, whether a request body may be read. A chunked body has no declared length, and
 * it is refused on every capped route because its size cannot be checked before it is buffered.
 */
final class RequestBodyLimit {

    static final String MEDIA_UPLOAD_PATH = "/api/v1/media";

    private static final String POST = "POST";

    private RequestBodyLimit() {
    }

    record Refusal(int status, String title, String detail) {
    }

    static Optional<Refusal> check(String method, String path, String contentLength, boolean chunked, long limit) {
        if (POST.equals(method) && MEDIA_UPLOAD_PATH.equals(path)) {
            return Optional.empty();
        }
        if (contentLength == null) {
            return chunked ? Optional.of(chunkedRefusal(limit)) : Optional.empty();
        }
        long length;
        try {
            length = Long.parseLong(contentLength.strip());
        } catch (NumberFormatException malformed) {
            return Optional.of(new Refusal(400, "Bad Request",
                    "The Content-Length header must be a number of bytes. Send the exact size of the body."));
        }
        if (length > limit) {
            return Optional.of(tooLarge(limit));
        }
        return Optional.empty();
    }

    private static Refusal tooLarge(long limit) {
        return new Refusal(413, "Payload Too Large", "The request body is larger than the " + limit
                + "-byte limit for this route. Send at most " + limit + " bytes, or upload media with"
                + " POST /api/v1/media, which accepts larger files.");
    }

    private static Refusal chunkedRefusal(long limit) {
        return new Refusal(413, "Payload Too Large", "This route does not accept a chunked request body, because its"
                + " size cannot be checked before it is read. Send a Content-Length header with at most " + limit
                + " bytes, or upload media with POST /api/v1/media.");
    }
}
