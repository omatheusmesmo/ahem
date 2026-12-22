package dev.omatheusmesmo.ahem.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

/**
 * The extra headers a proxy in front of Ahem wants: static values, read once, and optionally a token
 * from a command, run on first use and again after {@link #expire(Map)}.
 */
public final class ProxyCredentials {

    private static final int MAX_HEADERS = 10;
    private static final int MIN_REDACTED_LENGTH = 4;

    private final Map<String, Secret> fixed;
    private final String tokenHeader;
    private final TokenCommand tokenCommand;
    private Secret token;

    private ProxyCredentials(Map<String, Secret> fixed, String tokenHeader, TokenCommand tokenCommand) {
        this.fixed = fixed;
        this.tokenHeader = tokenHeader;
        this.tokenCommand = tokenCommand;
    }

    public static ProxyCredentials none() {
        return new ProxyCredentials(Map.of(), null, null);
    }

    /**
     * @param references static headers; a later one with the same name replaces an earlier one
     * @param spec the token command, or {@code null}
     * @param environment looks up an environment variable, returning {@code null} when unset
     */
    public static ProxyCredentials load(List<HeaderReference> references, TokenCommandSpec spec,
            UnaryOperator<String> environment) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        List<HeaderReference> effective = new ArrayList<>();
        for (int i = references.size() - 1; i >= 0; i--) {
            HeaderReference reference = references.get(i);
            if (reference == null) {
                throw new ProxyConfigurationException("A proxy header needs a name");
            }
            if (names.add(HeaderRules.requireName(reference.name()))) {
                effective.addFirst(reference);
            }
        }
        Map<String, Secret> fixed = new LinkedHashMap<>();
        for (HeaderReference reference : effective) {
            fixed.put(reference.name(), SecretValues.read(reference, environment));
        }
        String tokenHeader = null;
        TokenCommand command = null;
        if (spec != null) {
            if (spec.header() == null || spec.header().isBlank()) {
                throw new ProxyConfigurationException("The proxy token command needs the header to send the token in");
            }
            tokenHeader = HeaderRules.requireName(spec.header());
            if (names.contains(tokenHeader)) {
                throw new ProxyConfigurationException("The header " + tokenHeader
                        + " is configured both as a static header and for the token command");
            }
            command = new TokenCommand(spec);
        }
        if (fixed.size() > MAX_HEADERS) {
            throw new ProxyConfigurationException("At most " + MAX_HEADERS + " proxy headers can be configured");
        }
        return new ProxyCredentials(Collections.unmodifiableMap(fixed), tokenHeader, command);
    }

    public boolean isEmpty() {
        return fixed.isEmpty() && tokenCommand == null;
    }

    /** The headers for one request. Runs the token command when no token is held. */
    public synchronized Map<String, Secret> headers() {
        if (tokenCommand == null) {
            return fixed;
        }
        if (token == null) {
            token = tokenCommand.run();
        }
        Map<String, Secret> headers = new LinkedHashMap<>(fixed);
        headers.put(tokenHeader, token);
        return headers;
    }

    /**
     * Drops the token that a refused request carried, so the next {@link #headers()} runs the command
     * again. Returns whether a retry can send a newer token, which is never true without a command.
     */
    public synchronized boolean expire(Map<String, Secret> refused) {
        if (tokenCommand == null) {
            return false;
        }
        if (token != null && token == refused.get(tokenHeader)) {
            token = null;
        }
        return true;
    }

    /** Masks every proxy value in text that came from the network, in case a proxy echoes it. */
    public synchronized String redact(String text) {
        if (text == null) {
            return null;
        }
        String redacted = text;
        for (Secret secret : fixed.values()) {
            redacted = mask(redacted, secret);
        }
        return token == null ? redacted : mask(redacted, token);
    }

    private static String mask(String text, Secret secret) {
        return secret.reveal().length() < MIN_REDACTED_LENGTH ? text : text.replace(secret.reveal(), Secret.MASK);
    }
}
