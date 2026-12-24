package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.arc.Unremovable;
import io.quarkus.test.Mock;

/**
 * Keeps the tests away from the browser of whoever runs them. Says on standard error what would have opened.
 * When the system property {@link #APPROVE_WITH_CODE} is set, it also does what the consent page does after
 * someone authorizes: it calls the redirect address of the opened URL with that code and the same state. A system
 * property, because the command under test runs in another class loader than the test.
 */
@Mock
@Unremovable
@ApplicationScoped
class RecordingBrowserLauncher extends BrowserLauncher {

    static final String PREFIX = "Test browser opened: ";
    static final String APPROVE_WITH_CODE = "ahem.test.browser.approve-with-code";

    @Override
    public boolean open(String url) {
        System.err.println(PREFIX + url);
        String code = System.getProperty(APPROVE_WITH_CODE);
        return code == null || approve(url, code);
    }

    private static boolean approve(String authorizationUrl, String code) {
        Map<String, String> query = Arrays.stream(URI.create(authorizationUrl).getRawQuery().split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(pair -> pair[0],
                        pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
        URI callback = URI.create(query.get("redirect_uri") + "?code="
                + URLEncoder.encode(code, StandardCharsets.UTF_8) + "&state="
                + URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8));
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(callback).GET().build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode() == 200;
        } catch (IOException unreachable) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
