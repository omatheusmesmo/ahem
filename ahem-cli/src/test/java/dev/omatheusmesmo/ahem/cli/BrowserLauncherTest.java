package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BrowserLauncherTest {

    private static final String URL = "https://ahem.example/oauth/authorize?state=abc";
    private static final Predicate<Path> EVERYTHING_INSTALLED = path -> true;

    @Test
    void linuxUsesTheFirstInstalledOpenerByAbsolutePath() {
        Predicate<Path> onlyInBin = installed("/bin/xdg-open", "/usr/local/bin/xdg-open");

        assertEquals(Optional.of(List.of("/bin/xdg-open", URL)), BrowserLauncher.command(URL, "Linux", onlyInBin));
    }

    @Test
    void macAndWindowsUseTheirSystemOpeners() {
        assertEquals(Optional.of(List.of("/usr/bin/open", URL)),
                BrowserLauncher.command(URL, "Mac OS X", EVERYTHING_INSTALLED));
        assertEquals(
                Optional.of(List.of("C:\\Windows\\System32\\rundll32.exe", "url.dll,FileProtocolHandler", URL)),
                BrowserLauncher.command(URL, "Windows 11", EVERYTHING_INSTALLED));
    }

    @Test
    void noOpenerInTheSystemDirectoriesMeansNoCommandAndNoPathLookup() {
        assertTrue(BrowserLauncher.command(URL, "Linux", path -> false).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "file:///etc/passwd",
            "javascript:alert(1)",
            "ssh://host.example/",
            "vscode://extension/install",
            "https:///no-host",
            "not a url",
            "--help",
            ""
    })
    void anythingThatIsNotAWebUrlIsNeverHandedToAnOpener(String url) {
        assertTrue(BrowserLauncher.command(url, "Linux", EVERYTHING_INSTALLED).isEmpty(), url);
    }

    @Test
    void missingUrlIsRefused() {
        assertTrue(BrowserLauncher.command(null, "Linux", EVERYTHING_INSTALLED).isEmpty());
    }

    private static Predicate<Path> installed(String... paths) {
        Set<Path> present = Set.of(paths).stream().map(Path::of).collect(Collectors.toSet());
        return present::contains;
    }
}
