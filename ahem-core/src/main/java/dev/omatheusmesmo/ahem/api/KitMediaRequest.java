package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitMediaRequest(
        @NotBlank(message = "is required: the SHA-256 of the file, 64 hexadecimal characters") @Size(max = 64, message = "must be a SHA-256, 64 hexadecimal characters") String sha256,
        @Size(max = 1024, message = "must have at most {max} characters") String relativePath,
        @Size(max = 255, message = "must have at most {max} characters") String fileName,
        @Size(max = 1000, message = "must have at most {max} characters") String altText) {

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
