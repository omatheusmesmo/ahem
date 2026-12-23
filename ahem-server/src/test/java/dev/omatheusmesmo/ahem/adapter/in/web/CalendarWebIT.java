package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusIntegrationTest
class CalendarWebIT {

    private static final String SESSION_COOKIE = "ahem-session";

    @Test
    void calendarLoadsInNativeImage() {
        String session = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);

        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/calendar")
                .then()
                .statusCode(200)
                .body(containsString("Calendar"));
    }

    @Test
    void rescheduleRefusesAMonthThatIsNotAYearAndMonthWithoutRepeatingIt() {
        String session = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
        String slug = "ui-cal-" + UUID.randomUUID().toString().substring(0, 8);

        ExtractableResponse<Response> refused = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/calendar"))
                .formParam("id", UUID.randomUUID().toString())
                .formParam("series", slug)
                .formParam("month", "2027-07&flash=injected")
                .formParam("localDateTime", "2027-07-15T10:00:00")
                .when().post("/ui/calendar/reschedule")
                .then()
                .extract();

        assertEquals(400, refused.statusCode());
        assertFalse(refused.asString().contains("injected"), refused.asString());
    }
}
