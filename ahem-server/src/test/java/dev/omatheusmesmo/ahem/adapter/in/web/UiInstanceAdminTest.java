package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class UiInstanceAdminTest {

    private static final long MEBIBYTE = 1024L * 1024;

    @Test
    void anAdministratorOverridesTheLimitsOfOneUserAndChangesTheirRole() {
        TestUser user = TestUsers.create("editor");
        String session = WebSessionSupport.signIn("instance-admin-test");
        String page = "/ui/admin/users/" + user.id();
        String csrf = TestUsers.csrfOf(session, page);
        long bytes = 5 * MEBIBYTE + 7;
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("mediaBytes", bytes))
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(200);

        post(session, page + "/limits", Map.of("csrf-token", csrf, "mediaMebibytes", "5", "accounts", "3",
                "publicationsPerDay", ""), 303);
        usage(user.id()).then().body("mediaBytesLimit", equalTo((int) bytes), "accountsLimit", equalTo(3));

        for (String refused : List.of("-1", "abc", "999999999999")) {
            post(session, page + "/limits", Map.of("csrf-token", csrf, "mediaMebibytes", refused), 303);
        }
        usage(user.id()).then().body("accountsLimit", equalTo(3));

        post(session, page + "/limits", Map.of("csrf-token", csrf), 303);
        usage(user.id()).then().body("accountsLimit", equalTo(10));

        post(session, page + "/role", Map.of("csrf-token", csrf, "role", "reader"), 303);
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id())
                .then().body("roleCeiling", equalTo("reader"));

        given().cookie(SESSION_COOKIE, session).when().get("/ui/admin/instance")
                .then().statusCode(200).body(containsString("Public address"));
    }

    @Test
    void aForgedTokenChangesNothingAndAnUnknownUserIsNotFound() {
        TestUser user = TestUsers.create("editor");
        String session = WebSessionSupport.signIn("instance-admin-test");
        String page = "/ui/admin/users/" + user.id();
        String foreign = TestUsers.csrfOf(user.signIn(), "/ui/settings");
        for (String action : List.of("/limits", "/role")) {
            ExtractableResponse<Response> refused = post(session, page + action,
                    Map.of("csrf-token", foreign, "accounts", "1", "role", "reader"), 303);
            assertTrue(refused.header("Location").contains("/ui/error"), action);
        }
        usage(user.id()).then().body("accountsLimit", equalTo(10));

        String unknown = "/ui/admin/users/" + UUID.randomUUID();
        given().cookie(SESSION_COOKIE, session).when().get(unknown).then().statusCode(404);
        post(session, unknown + "/limits", Map.of("csrf-token", TestUsers.csrfOf(session, page)), 404);
    }

    @Test
    void anotherUserReachesNoneOfTheAdministrationPages() {
        TestUser target = TestUsers.create("editor");
        String session = TestUsers.create("approver").signIn();
        String page = "/ui/admin/users/" + target.id();
        String csrf = TestUsers.csrfOf(session, "/ui/settings");

        for (String path : List.of(page, "/ui/admin/instance")) {
            given().cookie(SESSION_COOKIE, session).when().get(path).then().statusCode(403);
        }
        post(session, page + "/limits", Map.of("csrf-token", csrf, "accounts", "1"), 403);
        post(session, page + "/role", Map.of("csrf-token", csrf, "role", "reader"), 403);
    }

    private static Response usage(UUID userId) {
        return ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + userId + "/usage");
    }

    private static ExtractableResponse<Response> post(String session, String path, Map<String, String> form,
            int status) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .contentType("application/x-www-form-urlencoded")
                .formParams(form)
                .when().post(path)
                .then().statusCode(status)
                .extract();
    }
}
