package dev.omatheusmesmo.ahem.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** The environment variables that configure the proxy credential without a configuration file. */
public final class ProxyEnvironment {

    public static final String HEADERS = "AHEM_PROXY_HEADERS";
    public static final String VALUE_PREFIX = "AHEM_PROXY_HEADER_";
    public static final String TOKEN_HEADER = "AHEM_PROXY_TOKEN_HEADER";
    public static final String TOKEN_COMMAND = "AHEM_PROXY_TOKEN_COMMAND";
    public static final String TOKEN_TIMEOUT = "AHEM_PROXY_TOKEN_TIMEOUT_SECONDS";

    private ProxyEnvironment() {
    }

    public static List<HeaderReference> headerReferences(List<String> names) {
        List<HeaderReference> references = new ArrayList<>();
        for (String name : names) {
            String trimmed = name.strip();
            if (!trimmed.isEmpty()) {
                references.add(new HeaderReference(trimmed, valueVariable(trimmed), null));
            }
        }
        return references;
    }

    public static List<HeaderReference> headerReferences(UnaryOperator<String> environment) {
        String names = environment.apply(HEADERS);
        return names == null || names.isBlank() ? List.of() : headerReferences(splitList(names));
    }

    public static Optional<TokenCommandSpec> tokenCommand(UnaryOperator<String> environment) {
        String header = blankToNull(environment.apply(TOKEN_HEADER));
        String command = blankToNull(environment.apply(TOKEN_COMMAND));
        if (header == null && command == null) {
            return Optional.empty();
        }
        return Optional.of(new TokenCommandSpec(header, command == null ? List.of() : splitList(command),
                timeout(blankToNull(environment.apply(TOKEN_TIMEOUT)))));
    }

    public static String valueVariable(String headerName) {
        return VALUE_PREFIX + headerName.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
    }

    /** Splits on commas; {@code \,} is a literal comma. */
    static List<String> splitList(String value) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length() && value.charAt(i + 1) == ',') {
                current.append(',');
                i++;
            } else if (c == ',') {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    private static Duration timeout(String seconds) {
        if (seconds == null) {
            return null;
        }
        try {
            return Duration.ofSeconds(Long.parseLong(seconds.strip()));
        } catch (NumberFormatException invalid) {
            throw new ProxyConfigurationException(TOKEN_TIMEOUT + " must be a whole number of seconds");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
