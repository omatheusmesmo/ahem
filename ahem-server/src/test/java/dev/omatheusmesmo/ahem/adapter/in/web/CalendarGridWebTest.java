package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class CalendarGridWebTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern ROW = Pattern.compile("<tr role=\"row\" class=\"cal-week[^\"]*\">(.*?)</tr>",
            Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td role=\"cell\"[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern DATE = Pattern.compile("datetime=\"([0-9-]+)\"");

    @ParameterizedTest
    @CsvSource({
            "2027-02, MONDAY, 4, 28",
            "2027-06, TUESDAY, 5, 30",
            "2027-09, WEDNESDAY, 5, 30",
            "2027-07, THURSDAY, 5, 31",
            "2027-10, FRIDAY, 5, 31",
            "2027-05, SATURDAY, 6, 31",
            "2027-08, SUNDAY, 6, 31",
            "2028-02, TUESDAY, 5, 29"
    })
    void eachMonthStartsInTheColumnOfItsWeekday(String month, DayOfWeek firstDay, int weeks, int days) {
        List<List<String>> grid = grid(page(month));

        assertEquals(weeks, grid.size());
        grid.forEach(week -> assertEquals(7, week.size()));
        assertEquals(month + "-01", grid.getFirst().get(firstDay.getValue() - 1));
        List<String> dates = grid.stream().flatMap(List::stream).filter(date -> !date.isEmpty()).toList();
        assertEquals(days, dates.size());
        dates.forEach(date -> assertEquals(month, date.substring(0, 7)));
        for (List<String> week : grid) {
            for (int column = 0; column < week.size(); column++) {
                if (!week.get(column).isEmpty()) {
                    assertEquals(column + 1, LocalDate.parse(week.get(column)).getDayOfWeek().getValue());
                }
            }
        }
    }

    @Test
    void theGridIsATableWithNamedDayHeadersAndMonthLinks() {
        String html = page("2027-01");

        assertTrue(html.contains("<caption>January 2027</caption>"), html);
        for (String day : List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")) {
            assertTrue(html.contains("scope=\"col\"><abbr title=\"" + day + "\">"), day);
        }
        assertTrue(html.contains("month=2026-12\" rel=\"prev\">Previous month</a>"), html);
        assertTrue(html.contains("month=2027-02\" rel=\"next\">Next month</a>"), html);
        assertTrue(html.contains(">Today</a>"), html);
        assertFalse(html.contains("<script"), html);
        assertFalse(html.contains("style=\""), html);
    }

    @Test
    void theMonthLinksKeepTheNetworkFilter() {
        String html = given().cookie(SESSION_COOKIE, login())
                .queryParam("month", "2027-01")
                .queryParam("network", "X")
                .when().get("/ui/calendar")
                .then().statusCode(200).extract().asString();

        assertTrue(html.contains("month=2027-02&amp;network=X\""), html);
    }

    @Test
    void theCurrentMonthMarksToday() {
        String session = login();
        String first = given().cookie(SESSION_COOKIE, session).when().get("/ui/calendar")
                .then().statusCode(200).extract().asString();
        Matcher today = Pattern.compile("datetime=\"([0-9-]+)\" aria-current=\"date\"").matcher(first);

        assertTrue(today.find(), first);
        assertFalse(today.find(), first);
    }

    @Test
    void anUnreadableMonthShowsTheCurrentOne() {
        for (String month : List.of("soon", "+999999999-12", "0000-01")) {
            assertTrue(page(month).contains("aria-current=\"date\""), month);
        }
    }

    private static String page(String month) {
        return given().cookie(SESSION_COOKIE, login())
                .queryParam("month", month)
                .when().get("/ui/calendar")
                .then().statusCode(200).extract().asString();
    }

    private static List<List<String>> grid(String html) {
        List<List<String>> weeks = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            List<String> week = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                Matcher date = DATE.matcher(cell.group(1));
                week.add(date.find() ? date.group(1) : "");
            }
            weeks.add(week);
        }
        return weeks;
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }
}
