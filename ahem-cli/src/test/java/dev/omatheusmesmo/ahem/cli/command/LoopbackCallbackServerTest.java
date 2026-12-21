package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.cli.command.LoopbackCallbackServer.CallbackResult;

class LoopbackCallbackServerTest {

    @Test
    void capturesCodeAndStateOnDynamicLoopbackPort() throws Exception {
        try (LoopbackCallbackServer loopback = LoopbackCallbackServer.start()) {
            String redirectUri = loopback.redirectUri();
            assertTrue(redirectUri.startsWith("http://127.0.0.1:"));
            assertTrue(redirectUri.endsWith("/callback"));

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder()
                            .uri(URI.create(redirectUri + "?code=ahcode_test&state=st1"))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(200, response.statusCode());
            CallbackResult result = loopback.await(5);
            assertEquals("ahcode_test", result.code());
            assertEquals("st1", result.state());
            assertNull(result.error());
        }
    }

    @Test
    void readsManualCallbackUrlQueryOrBareCode() throws Exception {
        var originalIn = System.in;
        try {
            System.setIn(new ByteArrayInputStream(
                    "http://127.0.0.1:8765/callback?code=ahcode_url&state=s1\n".getBytes(StandardCharsets.UTF_8)));
            CallbackResult fromUrl = AuthLoginCommand.readManualCallback("s1");
            assertEquals("ahcode_url", fromUrl.code());
            assertEquals("s1", fromUrl.state());

            System.setIn(new ByteArrayInputStream("?code=ahcode_q&state=s2\n".getBytes(StandardCharsets.UTF_8)));
            CallbackResult fromQuery = AuthLoginCommand.readManualCallback("s2");
            assertEquals("ahcode_q", fromQuery.code());
            assertEquals("s2", fromQuery.state());

            System.setIn(new ByteArrayInputStream("ahcode_bare\n".getBytes(StandardCharsets.UTF_8)));
            CallbackResult fromCode = AuthLoginCommand.readManualCallback("s3");
            assertEquals("ahcode_bare", fromCode.code());
            assertEquals("s3", fromCode.state());
        } finally {
            System.setIn(originalIn);
        }
    }
}
