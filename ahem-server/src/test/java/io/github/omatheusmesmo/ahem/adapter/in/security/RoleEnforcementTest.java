package io.github.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RoleEnforcementTest {

    @ParameterizedTest(name = "{0} key on {1} gets {2}")
    @CsvSource({
            "reader, approve, 403",
            "editor, approve, 403",
            "approver, approve, 200",
            "admin, approve, 200",
            "reader, edit, 403",
            "editor, edit, 200",
            "approver, edit, 200",
            "admin, edit, 200"
    })
    void eachRoleIncludesTheOnesBelowItAndNothingAbove(String role, String operation, int expectedStatus) {
        int status = ApiKeys.withKey(ApiKeys.secretWith(role))
                .when().get("/api/v1/probe/" + operation)
                .then().extract().statusCode();

        assertEquals(expectedStatus, status);
    }
}
