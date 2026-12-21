package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class RequestBodyLimitDecisionTest {

    private static final long LIMIT = 1_048_576L;

    @Test
    void mediaUploadIsExemptFromTheSmallLimit() {
        assertFalse(RequestBodyLimit.check("POST", "/api/v1/media", "9000000000", false, LIMIT).isPresent());
        assertFalse(RequestBodyLimit.check("POST", "/api/v1/media", null, true, LIMIT).isPresent());
    }

    @Test
    void mediaExemptionAppliesOnlyToPost() {
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check("GET", "/api/v1/media", "2000000", false,
                LIMIT);
        assertEquals(413, refusal.orElseThrow().status());
    }

    @Test
    void bodyAtTheLimitIsAcceptedAndOneByteMoreIsRefused() {
        assertFalse(RequestBodyLimit.check("POST", "/oauth/register", "1048576", false, LIMIT).isPresent());
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check("POST", "/oauth/register", "1048577", false,
                LIMIT);
        assertEquals(413, refusal.orElseThrow().status());
        assertEquals("Payload Too Large", refusal.get().title());
        assertTrue(refusal.get().detail().contains("1048576"));
    }

    @Test
    void chunkedBodyWithoutLengthIsRefusedOnCappedRoutes() {
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check("POST", "/api/v1/publications", null, true,
                LIMIT);
        assertEquals(413, refusal.orElseThrow().status());
        assertTrue(refusal.get().detail().contains("chunked"));
    }

    @Test
    void requestWithoutAnyBodyDeclarationPasses() {
        assertFalse(RequestBodyLimit.check("GET", "/api/v1/info", null, false, LIMIT).isPresent());
    }

    @Test
    void malformedContentLengthIsABadRequest() {
        assertEquals(400, RequestBodyLimit.check("POST", "/oauth/register", "twelve", false, LIMIT).orElseThrow()
                .status());
    }

    @Test
    void problemBodyEscapesTheInstancePath() {
        String json = RequestGuardFilter.problemJson(new RequestBodyLimit.Refusal(413, "Payload Too Large", "big"),
                "/a\"b\\c\u0001");
        assertEquals("{\"type\":\"about:blank\",\"title\":\"Payload Too Large\",\"status\":413,\"detail\":\"big\","
                + "\"instance\":\"/a\\\"b\\\\c\\u0001\"}", json);
    }
}
