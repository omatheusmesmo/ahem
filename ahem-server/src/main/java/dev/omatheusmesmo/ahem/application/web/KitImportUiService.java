package dev.omatheusmesmo.ahem.application.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.application.kits.KitImportService;
import dev.omatheusmesmo.ahem.application.kits.KitsConfig;

@ApplicationScoped
public class KitImportUiService {

    private final KitsConfig kits;
    private final KitImportService importer;

    KitImportUiService(KitsConfig kits, KitImportService importer) {
        this.kits = kits;
        this.importer = importer;
    }

    public List<String> listKitFolders() throws IOException {
        Path root = Path.of(kits.root()).normalize();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(root)) {
            return children.filter(Files::isDirectory)
                    .map(Path::getFileName)
                    .map(Path::toString)
                    .sorted(Comparator.naturalOrder())
                    .toList();
        }
    }

    public KitImportResponse dryRun(UUID ownerId, String relativePath, String startDate, boolean importAi) {
        try {
            return importer.importPath(ownerId, relativePath, LocalDate.parse(startDate), true, importAi);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public KitImportResponse run(UUID ownerId, String relativePath, String startDate, boolean importAi) {
        try {
            return importer.importPath(ownerId, relativePath, LocalDate.parse(startDate), false, importAi);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
