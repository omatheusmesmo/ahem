package dev.omatheusmesmo.ahem.application.kits;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.kit.KitFiles;
import dev.omatheusmesmo.ahem.kit.KitManifest;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitProblemKind;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

@ApplicationScoped
public class KitManifestReader {

    private final JqMapper jsonMapper;

    KitManifestReader(JqMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public KitManifest readIfPresent(Path seriesRoot, List<KitProblem> problems) throws IOException {
        Path manifestPath = seriesRoot.resolve("ahem.json");
        if (!Files.exists(manifestPath)) {
            return null;
        }
        try {
            return jsonMapper.fromJson(Files.readString(manifestPath), KitManifest.class);
        } catch (RuntimeException failure) {
            problems.add(new KitProblem(
                    KitProblemKind.PARSE_ERROR,
                    KitFiles.relativePath(seriesRoot, manifestPath),
                    "Could not parse ahem.json: " + failure.getMessage()));
            return null;
        }
    }
}
