package dev.omatheusmesmo.ahem.client;

/**
 * A header sent on every request, naming where its value lives: an environment variable
 * ({@code env}, with the {@code <env>_FILE} form) or an absolute file path ({@code file}). The value
 * itself is never part of the settings.
 */
public record HeaderReference(String name, String env, String file) {
}
