package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.arc.Unremovable;

/**
 * Opens a URL in the system browser, best effort: every caller also prints the URL. The opener is one of a fixed
 * list of absolute system paths and is never looked up through {@code PATH}, so a directory that someone else can
 * write to cannot supply the program that runs. Only {@code http} and {@code https} URLs with a host are handed
 * over, because the URL comes from the server and an opener would start whatever handles any other scheme.
 */
@ApplicationScoped
@Unremovable
public class BrowserLauncher {

    private static final List<String> LINUX_OPENERS = List.of("/usr/bin/xdg-open", "/bin/xdg-open",
            "/usr/local/bin/xdg-open");
    private static final List<String> MAC_OPENERS = List.of("/usr/bin/open");
    private static final List<String> WINDOWS_OPENERS = List.of("C:\\Windows\\System32\\rundll32.exe");
    private static final String WINDOWS_URL_HANDLER = "url.dll,FileProtocolHandler";

    public boolean open(String url) {
        Optional<List<String>> command = command(url, System.getProperty("os.name", ""), Files::isExecutable);
        if (command.isEmpty()) {
            return false;
        }
        ProcessBuilder builder = new ProcessBuilder(command.get());
        builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        try {
            builder.start();
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    static Optional<List<String>> command(String url, String osName, Predicate<Path> executable) {
        if (!isWebUrl(url)) {
            return Optional.empty();
        }
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return firstExecutable(MAC_OPENERS, executable).map(opener -> List.of(opener, url));
        }
        if (os.contains("win")) {
            return firstExecutable(WINDOWS_OPENERS, executable)
                    .map(opener -> List.of(opener, WINDOWS_URL_HANDLER, url));
        }
        return firstExecutable(LINUX_OPENERS, executable).map(opener -> List.of(opener, url));
    }

    private static Optional<String> firstExecutable(List<String> candidates, Predicate<Path> executable) {
        return candidates.stream().filter(candidate -> executable.test(Path.of(candidate))).findFirst();
    }

    private static boolean isWebUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            boolean web = "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
            return web && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }
}
