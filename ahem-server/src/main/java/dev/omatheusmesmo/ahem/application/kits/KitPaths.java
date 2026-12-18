package dev.omatheusmesmo.ahem.application.kits;

import java.nio.file.Path;

import dev.omatheusmesmo.ahem.domain.DomainException;

final class KitPaths {

    private KitPaths() {
    }

    static Path resolveUnderRoot(Path root, String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new DomainException("Kit path is required");
        }
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path candidate = normalizedRoot.resolve(relativePath.replace('\\', '/')).normalize();
        if (!candidate.startsWith(normalizedRoot)) {
            throw new DomainException("Kit path escapes the kits root");
        }
        return candidate;
    }
}
