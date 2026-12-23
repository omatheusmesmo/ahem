package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UiFirstSignInTest {

    @Test
    void aNewUserIsToldHowToConnectAnAccountAndCreateAKey() {
        TestUser approver = TestUsers.create("approver");
        given().cookie(SESSION_COOKIE, approver.signIn()).when().get("/ui/dashboard")
                .then().statusCode(200)
                .body(containsString("<span class=\"ui-user\">" + approver.username() + "</span>"),
                        containsString("Getting started"), containsString("Connect your first account"),
                        containsString("Create an API key"));
        given().cookie(SESSION_COOKIE, TestUsers.create("reader").signIn()).when().get("/ui/dashboard")
                .then().statusCode(200)
                .body(containsString("Getting started"), not(containsString("Connect your first account")),
                        not(containsString("href=\"/ui/import\"")), not(containsString("href=\"/ui/admin/")));
    }
}
