package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The developer app of the caller for one network. The secret is stored encrypted and never returned.
 */
public record NetworkAppRequest(
        @NotBlank @Size(max = 512) String clientId,
        @NotBlank @Size(max = 2048) String clientSecret) {

    @Override
    public String toString() {
        return "NetworkAppRequest[clientId=" + clientId + "]";
    }
}
