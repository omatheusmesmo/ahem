package dev.omatheusmesmo.ahem.adapter.in.security;

import static dev.omatheusmesmo.ahem.support.ProblemBodies.withoutRequestId;
import static io.restassured.RestAssured.given;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.Problems;
import io.restassured.response.Response;

/**
 * What the application listener answers for a path, without the path itself. The problem body echoes the
 * request path in {@code instance}, so the path, like the request id, is replaced by a placeholder before two answers are
 * compared.
 */
record PathPolicyAnswer(int status, String contentType, String authenticate, String body) {

    static PathPolicyAnswer anonymous(String path) {
        return of(given().redirects().follow(false).when().get(path), path);
    }

    static PathPolicyAnswer asAdmin(String path) {
        return of(ApiKeys.asAdmin().redirects().follow(false).when().get(path), path);
    }

    private static PathPolicyAnswer of(Response response, String path) {
        return new PathPolicyAnswer(response.statusCode(), response.contentType(),
                response.header("WWW-Authenticate"),
                withoutRequestId(Problems.withoutErrorId(response.asString())).replace(path, "{path}"));
    }
}
