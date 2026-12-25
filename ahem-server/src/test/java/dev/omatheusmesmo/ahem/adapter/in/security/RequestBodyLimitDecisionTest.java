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
        assertFalse(RequestBodyLimit.check("POST", "/api/v1/media", "9000000000", false, false, LIMIT).isPresent());
        assertFalse(RequestBodyLimit.check("POST", "/api/v1/media", null, true, false, LIMIT).isPresent());
    }

    @Test
    void aTicketUploadIsExemptFromTheSmallLimitOnlyForPutOnItsExactPath() {
        assertFalse(RequestBodyLimit.check("PUT", "/public/uploads/pay-load.m_ac", "9000000", false, false, LIMIT)
                .isPresent());
        assertFalse(RequestBodyLimit.check("PUT", "/public/uploads/a.b", null, true, false, LIMIT).isPresent());
        for (String path : new String[] { "/public/uploads/a", "/public/uploads/../../api/v1/posts",
                "/public/uploads/a.b/../../../api/v1/posts", "/public/uploads/a.b/c" }) {
            assertTrue(RequestBodyLimit.check("PUT", path, "9000000", false, false, LIMIT).isPresent(), path);
        }
        assertTrue(RequestBodyLimit.check("POST", "/public/uploads/a.b", "9000000", false, false, LIMIT).isPresent());
        assertEquals(413, RequestBodyLimit.checkUpload("PUT", "/public/uploads/a.b", "9000000", LIMIT).orElseThrow()
                .status());
    }

    @Test
    void mediaExemptionAppliesOnlyToPost() {
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check("GET", "/api/v1/media", "2000000", false,
                false, LIMIT);
        assertEquals(413, refusal.orElseThrow().status());
    }

    @Test
    void bodyAtTheLimitIsAcceptedAndOneByteMoreIsRefused() {
        assertFalse(RequestBodyLimit.check("POST", "/oauth/register", "1048576", false, false, LIMIT).isPresent());
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check("POST", "/oauth/register", "1048577", false,
                false, LIMIT);
        assertEquals(413, refusal.orElseThrow().status());
        assertEquals("Payload Too Large", refusal.get().title());
        assertTrue(refusal.get().detail().contains("1048576"));
    }

    @Test
    void chunkedBodyWithoutLengthIsRefusedOnCappedRoutes() {
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check("POST", "/api/v1/publications", null, true,
                false, LIMIT);
        assertEquals(413, refusal.orElseThrow().status());
        assertTrue(refusal.get().detail().contains("chunked"));
    }

    @Test
    void requestWithoutAnyBodyDeclarationPasses() {
        assertFalse(RequestBodyLimit.check("GET", "/api/v1/info", null, false, false, LIMIT).isPresent());
    }

    @Test
    void malformedContentLengthIsABadRequest() {
        assertEquals(400, RequestBodyLimit.check("POST", "/oauth/register", "twelve", false, false, LIMIT).orElseThrow()
                .status());
    }

    @Test
    void transferEncodingOverridesContentLength() {
        assertEquals(413, RequestBodyLimit.check("POST", "/oauth/register", "12", true, false, LIMIT).orElseThrow()
                .status());
    }

    @Test
    void http2BodyWithoutContentLengthIsRefusedOnlyForMethodsThatCarryABody() {
        assertEquals(413, RequestBodyLimit.check("PUT", "/api/v1/publications/1", null, false, true, LIMIT)
                .orElseThrow().status());
        assertFalse(RequestBodyLimit.check("DELETE", "/api/v1/api-keys/1", null, false, true, LIMIT).isPresent());
        assertFalse(RequestBodyLimit.check("GET", "/api/v1/info", null, false, true, LIMIT).isPresent());
    }
}
