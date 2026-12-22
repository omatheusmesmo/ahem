package dev.omatheusmesmo.ahem.kit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the files a manifest composition names. A file outside the kit, also through a link, is a
 * problem and is never opened. A composition with any problem is left out as a whole.
 */
final class KitCompositionScanner {

    private static final Set<String> NETWORKS = Set.of("x", "twitter", "linkedin", "instagram", "youtube");

    private final Path seriesRoot;
    private final Path postDir;
    private final List<KitProblem> problems;
    private boolean failed;

    private KitCompositionScanner(Path seriesRoot, Path postDir, List<KitProblem> problems) {
        this.seriesRoot = seriesRoot;
        this.postDir = postDir;
        this.problems = problems;
    }

    static Optional<KitCompositionDescriptor> scan(Path seriesRoot, Path postDir,
            KitManifest.KitManifestComposition composition, List<KitProblem> problems) throws IOException {
        KitCompositionScanner scanner = new KitCompositionScanner(seriesRoot.toAbsolutePath().normalize(),
                postDir.toAbsolutePath().normalize(), problems);
        KitCompositionDescriptor descriptor = scanner.read(composition);
        return scanner.failed ? Optional.empty() : Optional.of(descriptor);
    }

    private KitCompositionDescriptor read(KitManifest.KitManifestComposition composition) throws IOException {
        String text = text(composition.text(), composition.textFile());
        if (text == null) {
            invalid("The composition needs text or textFile");
        }
        List<KitMediaRef> media = media(composition.media());
        List<KitCompositionTarget> targets = new ArrayList<>();
        if (composition.targets() == null || composition.targets().isEmpty()) {
            invalid("The composition needs at least one target");
        } else {
            for (KitManifest.KitManifestTarget target : composition.targets()) {
                targets.add(target(target));
            }
        }
        return new KitCompositionDescriptor(composition.title(), text, media, targets);
    }

    private KitCompositionTarget target(KitManifest.KitManifestTarget target) throws IOException {
        String network = target.network() == null ? "" : target.network().strip().toLowerCase(Locale.ROOT);
        if (!NETWORKS.contains(network)) {
            invalid("Unknown composition network: " + target.network());
        }
        return new KitCompositionTarget(network, target.account(), target.format(), target.at(), target.single(),
                target.madeForKids(), target.title(), text(target.text(), target.textFile()),
                target.media() == null ? null : media(target.media()));
    }

    private String text(String inline, String file) throws IOException {
        if (file == null) {
            return inline;
        }
        if (inline != null) {
            invalid("Use text or textFile, not both");
            return inline;
        }
        Optional<Path> path = confined(file);
        return path.isPresent() ? KitFiles.readText(path.get()) : null;
    }

    private List<KitMediaRef> media(List<String> files) throws IOException {
        List<KitMediaRef> media = new ArrayList<>();
        if (files != null) {
            for (String file : files) {
                Optional<Path> path = confined(file);
                if (path.isPresent()) {
                    media.add(KitFiles.mediaRef(seriesRoot, path.get()));
                }
            }
        }
        return media;
    }

    private Optional<Path> confined(String file) throws IOException {
        Path path;
        try {
            path = postDir.resolve(file == null ? "" : file).normalize();
        } catch (InvalidPathException notAPath) {
            invalid("Invalid path in the composition: " + file);
            return Optional.empty();
        }
        if (!path.startsWith(seriesRoot)) {
            invalid("The composition names a file outside the kit: " + file);
            return Optional.empty();
        }
        if (!Files.isRegularFile(path)) {
            failed = true;
            problems.add(new KitProblem(KitProblemKind.MISSING_FILE, KitFiles.relativePath(seriesRoot, path),
                    "The composition names a file that is missing"));
            return Optional.empty();
        }
        if (!path.toRealPath().startsWith(seriesRoot.toRealPath())) {
            invalid("The composition names a file outside the kit: " + file);
            return Optional.empty();
        }
        return Optional.of(path);
    }

    private void invalid(String message) {
        failed = true;
        problems.add(new KitProblem(KitProblemKind.INVALID_LAYOUT, KitFiles.relativePath(seriesRoot, postDir),
                message));
    }
}
