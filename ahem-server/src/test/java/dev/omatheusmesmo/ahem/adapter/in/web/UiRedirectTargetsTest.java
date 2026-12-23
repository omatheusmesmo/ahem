package dev.omatheusmesmo.ahem.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class UiRedirectTargetsTest {

    private static final String CONSENT_RETURN = "/oauth/authorize?response_type=code&client_id=ahem-client"
            + "&redirect_uri=https%3A%2F%2Fclient.example%2Fcallback&state=abc&code_challenge=xyz"
            + "&code_challenge_method=S256&scope=editor";
    private static final String UNENCODED_CONSENT_RETURN = "/oauth/authorize?response_type=code&client_id=c"
            + "&redirect_uri=http://127.0.0.1:53682/callback&state=s&code_challenge=x&code_challenge_method=S256";

    static Stream<Arguments> allowedTargets() {
        return Stream.of(
                Arguments.of("/ui/dashboard"),
                Arguments.of("/ui/accounts"),
                Arguments.of("/ui/publication/confirm?id=2d1c4f0e-0000-4000-8000-000000000001&action=approve"),
                Arguments.of("/ui/calendar?series=weekly-blog&month=2027-07#day-1"),
                Arguments.of("/ui/calendar?next=http://example.com"),
                Arguments.of("/ui/accounts/connect/X"),
                Arguments.of("/ui/accounts/connect/X?app=own"),
                Arguments.of("/ui/accounts/connect/LINKEDIN?app=instance"),
                Arguments.of(CONSENT_RETURN),
                Arguments.of(UNENCODED_CONSENT_RETURN));
    }

    static Stream<Arguments> refusedTargets() {
        return Stream.of(
                Arguments.of((Object) null),
                Arguments.of(""),
                Arguments.of("/"),
                Arguments.of("/\\example.com"),
                Arguments.of("/ui\\..\\api"),
                Arguments.of("//example.com"),
                Arguments.of("//example.com/ui/dashboard"),
                Arguments.of("https://example.com"),
                Arguments.of("https://example.com/ui/dashboard"),
                Arguments.of("http:/ui/dashboard"),
                Arguments.of("javascript:alert(1)"),
                Arguments.of("ui/dashboard"),
                Arguments.of("/ui"),
                Arguments.of("/api/v1/publications"),
                Arguments.of("/oauth/token?grant_type=refresh_token"),
                Arguments.of("/oauth/authorize"),
                Arguments.of("/ui/../api"),
                Arguments.of("/ui/%2e%2e/api"),
                Arguments.of("/ui/%2E%2E/api"),
                Arguments.of("/ui/.%2e/api"),
                Arguments.of("/ui/%2e./api"),
                Arguments.of("/ui/%2f%2fexample.com"),
                Arguments.of("/ui/a%2Fb"),
                Arguments.of("/ui/a%5Cb"),
                Arguments.of("/ui/a%5cb"),
                Arguments.of("/ui/a%0Ab"),
                Arguments.of("/ui/a%00b"),
                Arguments.of("/ui/a%7Fb"),
                Arguments.of("/ui/accounts\n"),
                Arguments.of("/ui/accounts\r\nSet-Cookie: injected=1"),
                Arguments.of("/ui/accounts\u0000"),
                Arguments.of("/ui/accounts\u007F"),
                Arguments.of("/ui/a b"),
                Arguments.of("/ui/caf\u00E9"),
                Arguments.of("/ui/x//y"),
                Arguments.of("/ui//x"),
                Arguments.of("/ui/a?b=%0d%0aSet-Cookie:x=1"),
                Arguments.of("/ui/a?b=\\"),
                Arguments.of("/ui/x#a#b"),
                Arguments.of("/ui/a%zz"));
    }

    @ParameterizedTest
    @MethodSource("allowedTargets")
    void localPathsUnderTheUiAndTheConsentReturnAreFollowed(String candidate) {
        assertTrue(UiRedirectTargets.isAllowed(candidate));
        assertEquals(candidate, UiRedirectTargets.localTarget(candidate));
    }

    @ParameterizedTest
    @MethodSource("refusedTargets")
    void everythingElseFallsBackToTheDashboard(String candidate) {
        assertFalse(UiRedirectTargets.isAllowed(candidate));
        assertEquals(UiRedirectTargets.DEFAULT_TARGET, UiRedirectTargets.localTarget(candidate));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/ui/calendar?series=weekly-blog&month=2027-07", "/ui/a?b=%2F%2F", "/ui/a?x=%2e%2e" })
    void encodedSlashesAndDotsInTheQueryAreData(String candidate) {
        assertTrue(UiRedirectTargets.isAllowed(candidate));
    }

    @Test
    void refusedTargetIsDescribedByItsPathOnlyWithoutControlCharactersAndCapped() {
        assertEquals("/ui/xSet-Cookie: y", UiRedirectTargets.describeRefused("/ui/x\r\nSet-Cookie: y?code=secret&state=abc"));
        assertEquals("/ui/a", UiRedirectTargets.describeRefused("/ui/a#secret"));
        assertEquals(120, UiRedirectTargets.describeRefused("/ui/" + "a".repeat(300)).length());
        assertEquals("", UiRedirectTargets.describeRefused(null));
    }
}
