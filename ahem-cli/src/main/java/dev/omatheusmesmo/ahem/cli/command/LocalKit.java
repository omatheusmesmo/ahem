package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.kit.KitFiles;
import dev.omatheusmesmo.ahem.kit.KitManifest;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitProblemKind;
import dev.omatheusmesmo.ahem.kit.KitScanResult;
import dev.omatheusmesmo.ahem.kit.KitScanner;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Arc;

/** Scans a kit on this machine as the server does, with its {@code ahem.json}. */
final class LocalKit {

    private LocalKit() {
    }

    static KitScanResult scan(Path root) throws IOException {
        List<KitProblem> problems = new ArrayList<>();
        KitScanResult result = KitScanner.scan(root, manifest(root, problems));
        problems.addAll(result.problems());
        return new KitScanResult(result.descriptor(), problems);
    }

    /** Refuses a kit whose manifest or compositions cannot be read, so that none is left out unnoticed. */
    static KitScanResult scanForImport(Path root) throws CliException {
        try {
            List<KitProblem> problems = new ArrayList<>();
            KitManifest manifest = manifest(root, problems);
            KitScanResult result = KitScanner.scan(root, manifest);
            if (problems.isEmpty() && compositionsRead(manifest, result)) {
                return result;
            }
            problems.addAll(result.problems());
            throw CliException.usage("Cannot import the kit: " + problems.stream()
                    .map(problem -> problem.path() + ": " + problem.message())
                    .collect(Collectors.joining("; ")));
        } catch (IOException e) {
            throw CliException.usage("Cannot scan kit: " + e.getMessage());
        }
    }

    private static boolean compositionsRead(KitManifest manifest, KitScanResult result) {
        if (manifest == null || manifest.posts() == null) {
            return true;
        }
        return manifest.posts().stream()
                .filter(post -> post.composition() != null)
                .allMatch(post -> result.descriptor().posts().stream()
                        .anyMatch(scanned -> scanned.kitFolder().equals(post.folder())
                                && scanned.composition() != null));
    }

    private static KitManifest manifest(Path root, List<KitProblem> problems) throws IOException {
        Path file = root.resolve("ahem.json");
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return Arc.container().instance(JqMapper.class).get()
                    .fromJson(Files.readString(file), KitManifest.class);
        } catch (RuntimeException failure) {
            problems.add(new KitProblem(KitProblemKind.PARSE_ERROR, KitFiles.relativePath(root, file),
                    "Could not parse ahem.json: " + failure.getMessage()));
            return null;
        }
    }
}
