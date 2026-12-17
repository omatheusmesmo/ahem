package io.github.omatheusmesmo.ahem.api;

/**
 * One failed validation constraint of a {@link ProblemResponse}.
 *
 * @param field path of the invalid value, for example {@code roles[0]}
 * @param in part of the request it came from: {@code body}, {@code query}, {@code path}, {@code header} or {@code form}
 * @param message what is wrong with it
 */
public record ProblemViolation(String field, String in, String message) {
}
