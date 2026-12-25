package dev.omatheusmesmo.ahem.cli.command;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.KitAccountRequest;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionRequest;
import dev.omatheusmesmo.ahem.api.KitCompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.KitDescriptorRequest;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.api.KitItemRequest;
import dev.omatheusmesmo.ahem.api.KitMediaRequest;
import dev.omatheusmesmo.ahem.api.KitPostRequest;
import dev.omatheusmesmo.ahem.api.KitPublicationRequest;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.api.KitSeriesRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.CompositionBlockedException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.kit.KitCompositionDescriptor;
import dev.omatheusmesmo.ahem.kit.KitDescriptor;
import dev.omatheusmesmo.ahem.kit.KitItemDescriptor;
import dev.omatheusmesmo.ahem.kit.KitMediaRef;
import dev.omatheusmesmo.ahem.kit.KitPostDescriptor;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitPublicationDescriptor;
import dev.omatheusmesmo.ahem.kit.KitScanResult;
import dev.omatheusmesmo.ahem.kit.KitSeriesDescriptor;

@CommandDefinition(generateHelp = true, name = "import", description = "Import a local kit into the server")
public class KitImportCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Directory of the kit to import")
    String directory;

    @Option(name = "start", description = "Start date of the import (yyyy-MM-dd)")
    String start;

    @Option(name = "dry-run", hasValue = false, description = "Let the server check the kit without importing; uploads the media it lacks")
    boolean dryRun;

    @Option(name = "ai-generated", hasValue = false, description = "Mark every imported element as AI generated")
    boolean aiGenerated;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Path root = Path.of(requireDirectory()).toAbsolutePath().normalize();
        LocalDate startDate = start == null || start.isBlank() ? null : parseDate(start);

        KitScanResult scan = LocalKit.scanForImport(root);
        KitDescriptor descriptor = scan.descriptor();
        KitDescriptorRequest request = toRequest(descriptor, aiGenerated);

        Map<String, Path> files = mediaFiles(root, descriptor);
        Set<String> known = knownHashes(session, files.keySet());
        int uploaded = 0;
        if (dryRun && !known.containsAll(files.keySet())) {
            System.err.println("Dry run: uploading the media the server lacks, so that it can check the kit."
                    + " Nothing else is saved.");
        }
        for (Map.Entry<String, Path> entry : files.entrySet()) {
            if (known.contains(entry.getKey())) {
                continue;
            }
            Path file = entry.getValue();
            session.api().call(session.settings(), (api, auth) -> api.upload(auth, file.toFile()));
            uploaded++;
            if (System.console() != null) {
                System.err.println("uploaded " + uploaded + "/" + files.size() + " files");
            }
        }

        KitImportResponse response;
        try {
            response = session.api().call(session.settings(), (api, auth) -> api.importKit(auth,
                    new KitImportRequest(request, startDate, dryRun, aiGenerated)));
        } catch (CompositionBlockedException blocked) {
            printResponse(session, withScanProblems(new KitImportResponse(List.of(), List.of(), List.of(), List.of(),
                    List.of(), blocked.findings()), scan.problems()));
            throw blocked;
        }
        printResponse(session, withScanProblems(response, scan.problems()));
        if (dryRun) {
            failOnErrorFindings(response);
        }
    }

    private static KitImportResponse withScanProblems(KitImportResponse response, List<KitProblem> local) {
        List<KitScanProblemResponse> problems = Stream.concat(
                local.stream().map(problem -> new KitScanProblemResponse(problem.kind().name(), problem.path(),
                        problem.message())),
                response.scanProblems().stream())
                .toList();
        return new KitImportResponse(response.created(), response.updated(), response.skipped(), problems,
                response.calendarFindings(), response.compositionFindings());
    }

    private static void failOnErrorFindings(KitImportResponse response) throws CliException {
        if (response.compositionFindings().stream().anyMatch(finding -> "ERROR".equals(finding.severity()))) {
            throw new CliException(CliException.BLOCKED, 0, "Blocked by findings",
                    "The import would be refused: see the composition findings of severity ERROR");
        }
    }

    private String requireDirectory() throws CliException {
        if (directory == null || directory.isBlank()) {
            throw CliException.usage("Pass the kit directory");
        }
        return directory.strip();
    }

    private static LocalDate parseDate(String value) throws CliException {
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            throw CliException.usage("--start must be an ISO date (yyyy-MM-dd)");
        }
    }

    private static KitDescriptorRequest toRequest(KitDescriptor descriptor, boolean aiGenerated) {
        KitSeriesDescriptor series = descriptor.series();
        Boolean seriesAi = aiGenerated ? Boolean.TRUE : series.aiGenerated();
        KitSeriesRequest seriesRequest = new KitSeriesRequest(series.slug(), series.title(), series.timezone(),
                seriesAi);
        List<KitPostRequest> posts = descriptor.posts().stream().map(post -> toPost(post, aiGenerated)).toList();
        List<KitAccountRequest> accounts = descriptor.accounts().stream()
                .map(account -> new KitAccountRequest(account.network(), account.handle()))
                .toList();
        return new KitDescriptorRequest(seriesRequest, posts, accounts);
    }

    private static KitPostRequest toPost(KitPostDescriptor post, boolean aiGenerated) {
        Boolean postAi = aiGenerated ? Boolean.TRUE : post.aiGenerated();
        List<KitPublicationRequest> publications = post.publications().stream()
                .map(publication -> toPublication(publication, aiGenerated))
                .toList();
        return new KitPostRequest(post.kitFolder(), post.ordinal(), post.slug(), post.title(), post.plannedDate(),
                postAi, publications, post.composition() == null ? null : toComposition(post.composition()));
    }

    private static KitCompositionRequest toComposition(KitCompositionDescriptor composition) {
        List<KitCompositionTargetRequest> targets = composition.targets().stream()
                .map(target -> new KitCompositionTargetRequest(target.network(), target.account(), target.format(),
                        target.at(), target.single(), target.madeForKids(), target.title(), target.text(),
                        target.media() == null ? null : toMedia(target.media())))
                .toList();
        return new KitCompositionRequest(composition.title(), composition.text(), toMedia(composition.media()),
                targets);
    }

    private static List<KitMediaRequest> toMedia(List<KitMediaRef> media) {
        return media.stream()
                .map(reference -> new KitMediaRequest(reference.sha256(), reference.relativePath(),
                        reference.fileName(), reference.altText()))
                .toList();
    }

    private static KitPublicationRequest toPublication(KitPublicationDescriptor publication, boolean aiGenerated) {
        Boolean publicationAi = aiGenerated ? Boolean.TRUE : publication.aiGenerated();
        List<KitItemRequest> items = publication.items().stream().map(KitImportCommand::toItem).toList();
        return new KitPublicationRequest(publication.kitFolder(), publication.format().name(),
                publication.scheduledTime(), publicationAi, publication.madeForKids(), items);
    }

    private static KitItemRequest toItem(KitItemDescriptor item) {
        return new KitItemRequest(item.position(), item.title(), item.text(), toMedia(item.media()), item.altText());
    }

    private static Map<String, Path> mediaFiles(Path root, KitDescriptor descriptor) {
        Map<String, Path> files = new LinkedHashMap<>();
        for (KitPostDescriptor post : descriptor.posts()) {
            referencedMedia(post).forEach(reference -> {
                String hash = reference.sha256() == null ? null : reference.sha256().strip().toLowerCase(Locale.ROOT);
                if (hash != null && !hash.isBlank() && reference.relativePath() != null) {
                    files.putIfAbsent(hash, root.resolve(reference.relativePath()));
                }
            });
        }
        return files;
    }

    private static Stream<KitMediaRef> referencedMedia(KitPostDescriptor post) {
        Stream<KitMediaRef> published = post.publications().stream()
                .flatMap(publication -> publication.items().stream())
                .flatMap(item -> item.media().stream());
        KitCompositionDescriptor composition = post.composition();
        if (composition == null) {
            return published;
        }
        Stream<KitMediaRef> overridden = composition.targets().stream()
                .filter(target -> target.media() != null)
                .flatMap(target -> target.media().stream());
        return Stream.concat(published, Stream.concat(composition.media().stream(), overridden));
    }

    private static Set<String> knownHashes(Session session, Set<String> hashes) throws CliException {
        Set<String> known = new HashSet<>();
        for (String hash : hashes) {
            try {
                session.api().call(session.settings(), (api, auth) -> api.findBySha256(auth, hash));
                known.add(hash);
            } catch (CliException e) {
                if (e.status() != 404) {
                    throw e;
                }
            }
        }
        return known;
    }

    private void printResponse(Session session, KitImportResponse response) throws CliException {
        if (!options.table()) {
            session.output().print(toMap(response));
            return;
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("created", response.created().size());
        fields.put("updated", response.updated().size());
        fields.put("skipped", response.skipped().size());
        fields.put("scanProblems", response.scanProblems().size());
        fields.put("calendarFindings", response.calendarFindings().size());
        fields.put("compositionFindings", response.compositionFindings().size());
        session.output().print(fields);
        for (KitScanProblemResponse problem : response.scanProblems()) {
            System.out.println("problem  " + problem.kind() + "  " + problem.path() + "  " + problem.message());
        }
        for (CalendarFindingResponse finding : response.calendarFindings()) {
            System.out.println("finding  " + finding.rule() + "  " + finding.date() + "  " + finding.message());
        }
        for (KitCompositionFindingResponse finding : response.compositionFindings()) {
            System.out.println("composition  " + finding.postKitFolder() + "  " + finding.severity() + "  "
                    + finding.field() + "  " + finding.message());
        }
    }

    private static Map<String, Object> toMap(KitImportResponse response) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", response.created().stream().map(KitImportCommand::toPublicationResultMap).toList());
        out.put("updated", response.updated().stream().map(KitImportCommand::toPublicationResultMap).toList());
        out.put("skipped", response.skipped().stream().map(KitImportCommand::toSkippedMap).toList());
        out.put("scanProblems", response.scanProblems().stream().map(KitImportCommand::toProblemMap).toList());
        out.put("calendarFindings",
                response.calendarFindings().stream().map(CalendarCommand::findingFields).toList());
        out.put("compositionFindings", response.compositionFindings());
        return out;
    }

    private static Map<String, Object> toPublicationResultMap(KitImportPublicationResult result) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("publicationId", result.publicationId() == null ? null : result.publicationId().toString());
        out.put("postKitFolder", result.postKitFolder());
        out.put("publicationKitFolder", result.publicationKitFolder());
        out.put("format", result.format());
        out.put("aiGenerated", result.aiGenerated());
        if (result.format().startsWith("YOUTUBE")) {
            out.put("madeForKids", result.madeForKids());
        }
        return out;
    }

    private static Map<String, Object> toSkippedMap(KitImportSkippedResult result) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("publicationId", result.publicationId() == null ? null : result.publicationId().toString());
        out.put("postKitFolder", result.postKitFolder());
        out.put("publicationKitFolder", result.publicationKitFolder());
        out.put("reason", result.reason());
        return out;
    }

    private static Map<String, Object> toProblemMap(KitScanProblemResponse problem) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", problem.kind());
        out.put("path", problem.path());
        out.put("message", problem.message());
        return out;
    }
}
