package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import dev.omatheusmesmo.ahem.cli.CliException;

final class LoopbackCallbackServer implements AutoCloseable {

    private static final String CALLBACK_PATH = "/callback";
    private static final byte[] SUCCESS_HTML = ("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"><title>Ahem CLI</title></head>"
            + "<body><h1>Signed in</h1><p>You can close this browser tab and return to your terminal.</p></body></html>")
            .getBytes(StandardCharsets.UTF_8);
    private static final byte[] ERROR_HTML = ("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"><title>Ahem CLI</title></head>"
            + "<body><h1>Sign-in failed</h1><p>Return to your terminal for details.</p></body></html>")
            .getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;
    private final CompletableFuture<CallbackResult> result;
    private final String redirectUri;

    private LoopbackCallbackServer(HttpServer server) {
        this.server = server;
        this.result = new CompletableFuture<>();
        int port = server.getAddress().getPort();
        this.redirectUri = "http://127.0.0.1:" + port + CALLBACK_PATH;
        this.server.createContext(CALLBACK_PATH, this::handle);
        this.server.start();
    }

    static LoopbackCallbackServer start() throws CliException {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            return new LoopbackCallbackServer(server);
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0,
                    "Cannot start loopback callback server", e.getMessage());
        }
    }

    String redirectUri() {
        return redirectUri;
    }

    CallbackResult await(long timeoutSeconds) throws CliException {
        try {
            return result.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CliException(CliException.FAILURE, 0, "Login interrupted", "Restart ahem auth login");
        } catch (TimeoutException timedOut) {
            throw new CliException(CliException.AUTHENTICATION, 0,
                    "Login timed out", "No browser callback was received before the timeout expired");
        } catch (ExecutionException failed) {
            throw new CliException(CliException.FAILURE, 0, "Login failed", "Callback handling failed");
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        String error = params.get("error");
        String code = params.get("code");
        String state = params.get("state");
        boolean ok = error == null && code != null && !code.isBlank();
        byte[] body = ok ? SUCCESS_HTML : ERROR_HTML;
        exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(ok ? 200 : 400, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
        result.complete(new CallbackResult(code, state, error, params.get("error_description")));
    }

    static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> values = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return values;
        }
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            values.put(key, value);
        }
        return values;
    }

    record CallbackResult(String code, String state, String error, String errorDescription) {
    }
}
