package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.Set;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/api-keys}.
 *
 * @param name label that tells the keys apart, for example the client that will use it
 * @param roles roles granted to the key: {@code reader}, {@code editor}, {@code approver} or {@code admin}
 * @param expiresAt optional expiration timestamp; absent means the key does not expire automatically
 */
public record ApiKeyCreateRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 128, message = "must have at most {max} characters") String name,
        @NotEmpty(message = "must not be empty; give at least one entry") @Size(max = 4, message = "must have at most {max} entries") Set<@NotNull(message = "is required") @Pattern(regexp = "reader|editor|approver|admin", message = "must be one of reader, editor, approver, admin") String> roles,
        Instant expiresAt) {

    public ApiKeyCreateRequest(String name, Set<String> roles) {
        this(name, roles, null);
    }
}
