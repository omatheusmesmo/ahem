package dev.omatheusmesmo.ahem.cli;

import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

/**
 * The {@code proxy} section of the configuration file. Header values are never stored here: a header
 * names an environment variable or a file that holds its value. A {@code tokenCommand} with nothing in
 * it is no token command: the mapper can produce one for a file that has no such key at all.
 */
@JqMapped
public record StoredProxy(List<StoredHeader> headers, StoredTokenCommand tokenCommand) {

    public StoredProxy {
        if (new StoredTokenCommand(null, null, null).equals(tokenCommand)) {
            tokenCommand = null;
        }
    }

    @JqMapped
    public record StoredHeader(String name, String env, String file) {
    }

    @JqMapped
    public record StoredTokenCommand(String header, List<String> command, Integer timeoutSeconds) {
    }
}
