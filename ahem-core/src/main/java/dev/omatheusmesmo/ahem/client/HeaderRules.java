package dev.omatheusmesmo.ahem.client;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** What may be sent as an extra header: a token name the client does not own and a single line value. */
final class HeaderRules {

    static final int MAX_VALUE_LENGTH = 16 * 1024;

    private static final int MAX_NAME_LENGTH = 128;
    private static final Pattern TOKEN = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    private static final Set<String> OWNED_BY_THE_CLIENT = Set.of(
            "accept", "accept-encoding", "authorization", "connection", "content-encoding", "content-length",
            "content-type", "cookie", "expect", "host", "if-match", "keep-alive", "te", "trailer",
            "transfer-encoding", "upgrade", "x-ahem-totp");

    private HeaderRules() {
    }

    static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new ProxyConfigurationException("A proxy header needs a name");
        }
        if (name.length() > MAX_NAME_LENGTH || !TOKEN.matcher(name).matches()) {
            throw new ProxyConfigurationException(
                    "A proxy header name may only contain HTTP token characters, at most " + MAX_NAME_LENGTH);
        }
        if (OWNED_BY_THE_CLIENT.contains(name.toLowerCase(Locale.ROOT))) {
            throw new ProxyConfigurationException("The header " + name + " belongs to the client and cannot be set");
        }
        return name;
    }

    static boolean isValue(String value) {
        return !value.isBlank() && value.length() <= MAX_VALUE_LENGTH
                && value.chars().allMatch(c -> c == '\t' || c >= ' ' && c < 127);
    }
}
