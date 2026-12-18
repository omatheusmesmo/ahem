package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;

public record KitMediaRequest(
        @NotBlank String sha256,
        String relativePath,
        String fileName) {

    public KitMediaRequest {
        if (sha256 != null) {
            sha256 = sha256.strip().toLowerCase();
        }
    }

    public boolean validSha256() {
        return sha256 != null && sha256.matches("[a-f0-9]{64}");
    }
}
