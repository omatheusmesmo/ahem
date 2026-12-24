package dev.omatheusmesmo.ahem.support;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Reads the version a person would have been shown, which approving and publishing now have to send back.
 */
public final class Versions {

    private Versions() {
    }

    public static long of(Object publication) {
        Number version = ApiKeys.asAdmin()
                .when().get("/api/v1/publications/" + publication)
                .then().statusCode(200)
                .extract().path("version");
        return version.longValue();
    }

    public static String approvePath(Object publication) {
        return "/api/v1/publications/" + publication + "/approve?version=" + of(publication);
    }

    public static String publishNowPath(Object publication) {
        return "/api/v1/publications/" + publication + "/publish-now?version=" + of(publication);
    }

    public static List<Map<String, Object>> reviewed(Object... publications) {
        return Arrays.stream(publications)
                .map(publication -> Map.<String, Object> of("id", publication.toString(), "version", of(publication)))
                .toList();
    }
}
