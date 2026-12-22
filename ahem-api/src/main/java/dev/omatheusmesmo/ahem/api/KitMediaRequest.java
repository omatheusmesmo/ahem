package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitMediaRequest(
        @NotBlank @Size(max = 64) String sha256,
        @Size(max = 1024) String relativePath,
        @Size(max = 255) String fileName,
        @Size(max = 1000) String altText) {

    public KitMediaRequest {
        if (sha256 != null) {
            sha256 = sha256.strip().toLowerCase();
        }
    }

    public KitMediaRequest(String sha256, String relativePath, String fileName) {
        this(sha256, relativePath, fileName, null);
    }

    public boolean validSha256() {
        return sha256 != null && sha256.matches("[a-f0-9]{64}");
    }
}
