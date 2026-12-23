package dev.omatheusmesmo.ahem.application.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ConnectionFailureTest {

    @ParameterizedTest
    @CsvSource({
            "access_denied,DENIED",
            "user_cancelled_login,DENIED",
            "user_cancelled_authorize,DENIED",
            "redirect_uri_mismatch,REDIRECT_MISMATCH",
            "unauthorized_scope_error,APP_NOT_ALLOWED",
            "org_internal,BLOCKED_BY_ORGANIZATION",
            "temporarily_unavailable,NETWORK_UNAVAILABLE",
            "<script>,UNKNOWN"
    })
    void redirectErrorsAreClassified(String error, ConnectionFailure expected) {
        assertEquals(expected, ConnectionFailure.ofRedirectError(error));
    }

    @ParameterizedTest
    @CsvSource({
            "invalid_redirect_uri,REDIRECT_MISMATCH",
            "redirect_uri_mismatch,REDIRECT_MISMATCH",
            "invalid_client,BAD_CLIENT_CREDENTIALS",
            "unauthorized_client,APP_NOT_ALLOWED",
            "invalid_grant,CODE_EXPIRED",
            "invalid_request,UNKNOWN"
    })
    void tokenErrorsAreClassified(String error, ConnectionFailure expected) {
        assertEquals(expected, ConnectionFailure.ofTokenError(error));
    }
}
