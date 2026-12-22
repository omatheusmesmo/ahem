package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.util.Map;

import dev.omatheusmesmo.ahem.client.Origins;
import dev.omatheusmesmo.ahem.client.ProxyConfigurationException;
import dev.omatheusmesmo.ahem.client.ProxyCredentials;
import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.ProxyTokenException;
import dev.omatheusmesmo.ahem.client.Secret;

/** The server a command talks to, with what a proxy in front of it needs. */
public record ServerConnection(String server, ProxyCredentials proxy, boolean verbose) {

    public Map<String, Secret> proxyHeaders() throws CliException {
        try {
            return proxy.headers();
        } catch (ProxyTokenException failure) {
            throw new CliException(CliException.AUTHENTICATION, 0, "Proxy token command failed",
                    failure.getMessage());
        } catch (ProxyConfigurationException invalid) {
            throw CliException.usage(invalid.getMessage());
        }
    }

    /** The headers for one target: none unless it is on the configured server's origin. */
    public Map<String, Secret> proxyHeadersFor(URI target) throws CliException {
        return Origins.same(URI.create(server), target) ? proxyHeaders() : Map.of();
    }

    CliException refused(ProxyRefusal refusal) {
        return new ProxyRefusedCliException(CliException.AUTHENTICATION, refusal);
    }

    void traceRequest(String method, URI uri, Iterable<String> secretHeaders) {
        if (verbose) {
            System.err.println("> " + method + " " + uri.getScheme() + "://" + uri.getRawAuthority()
                    + uri.getRawPath());
            secretHeaders.forEach(name -> System.err.println("> " + name + ": " + Secret.MASK));
        }
    }

    void traceResponse(int status) {
        if (verbose) {
            System.err.println("< " + status);
        }
    }
}
