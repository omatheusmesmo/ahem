package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** An access token the caller generated at the network. It is stored encrypted and never returned. */
public record PastedTokenRequest(
        @NotBlank @Size(max = PastedTokenRequest.MAX_LENGTH) @Pattern(regexp = NetworkAppRequest.ONE_VALUE) String token) {

    public static final int MAX_LENGTH = 2048;

    @Override
    public String toString() {
        return "PastedTokenRequest[]";
    }
}
