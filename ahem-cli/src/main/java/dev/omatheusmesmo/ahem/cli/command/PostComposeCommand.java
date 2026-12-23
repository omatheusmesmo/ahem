package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.CompositionPreviewResponse;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.CompositionBlockedException;
import dev.omatheusmesmo.ahem.cli.Session;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Arc;

@CommandDefinition(generateHelp = true, name = "compose", description = "Write a post once and turn it into drafts for several "
        + "networks. Nothing is scheduled, approved or published. Exit code 5 means an error finding blocked it")
public class PostComposeCommand extends AhemCommand {

    private static final String ERROR = "ERROR";

    @Mixin
    GlobalOptions options;

    @Argument(description = "The post, as <series>/<post>", completer = PostRefCompleter.class)
    String post;

    @Option(name = "title", description = "Title, for the networks that have one")
    String title;

    @Option(name = "text", description = "Text of the post")
    String text;

    @Option(name = "text-file", description = "Path to a file with the text of the post")
    String textFile;

    @OptionList(name = "media", valueSeparator = OptionList.NO_SEPARATOR, description = "Media asset id, or a file to upload first. Repeat for more")
    List<String> media;

    @OptionList(name = "to", valueSeparator = OptionList.NO_SEPARATOR, completer = TargetCompleter.class, description = "Target as <network>[:<account>]. Repeat for more")
    List<String> targets;

    @OptionList(name = "override", valueSeparator = OptionList.NO_SEPARATOR, description = "<network>.<field>=<value or @file> (write @@ for a leading @). Fields: title, text, "
            + "media, format, schedule, single, made-for-kids")
    List<String> overrides;

    @Option(name = "schedule", description = "Proposed time, ISO-8601 or local time of the series. "
            + "The publication stays a draft")
    String schedule;

    @Option(name = "ai-generated", hasValue = false, description = "Mark the content as AI generated")
    boolean aiGenerated;

    @Option(name = "file", description = "JSON composition (the shape of 'post composition get') "
            + "instead of the content flags")
    String file;

    @Option(name = "dry-run", hasValue = false, description = "Only preview: save nothing")
    boolean dryRun;

    @Option(name = "apply", hasValue = false, description = "Save and create or update the drafts")
    boolean apply;

    @Option(name = "only-valid", hasValue = false, description = "With --apply, write the targets without errors instead of nothing")
    boolean onlyValid;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        PostRef ref = PostRef.parse(post);
        ComposeArguments arguments = new ComposeArguments(title, text, textFile, listOf(media), listOf(targets),
                listOf(overrides), schedule, aiGenerated);
        checkModes(arguments);
        CompositionRequest written = file == null ? null : fromFile();
        UUID postId = ref.id(session);
        if (written == null && arguments.given()) {
            written = arguments.toRequest(session, ref.series());
        }
        if (apply) {
            save(session, postId, written);
            apply(session, postId);
        } else if (dryRun) {
            preview(session, postId, written != null ? written : stored(session, postId));
        } else {
            save(session, postId, written);
            preview(session, postId, written != null ? written : stored(session, postId));
        }
    }

    private void checkModes(ComposeArguments arguments) throws CliException {
        if (dryRun && apply) {
            throw CliException.usage("Pass --dry-run or --apply, not both");
        }
        if (onlyValid && !apply) {
            throw CliException.usage("--only-valid goes with --apply");
        }
        if (file != null && arguments.given()) {
            throw CliException.usage("Pass --file or the content flags, not both");
        }
    }

    private CompositionRequest fromFile() throws CliException {
        String json = ComposeArguments.read(file, "--file");
        try {
            return Arc.container().instance(JqMapper.class).get().fromJson(json, CompositionRequest.class);
        } catch (RuntimeException e) {
            throw CliException.usage("--file is not a composition: " + e.getMessage());
        }
    }

    private static void save(Session session, UUID postId, CompositionRequest request) throws CliException {
        if (request != null) {
            session.api().call(session.settings(), (api, auth) -> api.saveComposition(auth, postId, request));
        }
    }

    private static CompositionRequest stored(Session session, UUID postId) throws CliException {
        CompositionResponse stored = session.api().call(session.settings(),
                (api, auth) -> api.composition(auth, postId));
        return new CompositionRequest(stored.title(), stored.body(), stored.aiGenerated(), stored.media(),
                stored.targets());
    }

    private void preview(Session session, UUID postId, CompositionRequest request) throws CliException {
        CompositionPreviewResponse preview = session.api().call(session.settings(),
                (api, auth) -> api.previewComposition(auth, postId, request));
        if (options.table()) {
            CompositionTables tables = tables(session);
            tables.planned(preview.publications());
            tables.findings(preview.findings());
        } else {
            session.output().printRaw(preview);
        }
        if (preview.findings().stream().anyMatch(finding -> ERROR.equals(finding.severity()))) {
            throw new CliException(CliException.BLOCKED, 0, "Blocked by findings",
                    "Applying this composition would be refused: see the findings of severity ERROR");
        }
    }

    private void apply(Session session, UUID postId) throws CliException {
        CompositionApplyResponse response;
        try {
            response = session.api().call(session.settings(), (api, auth) -> api.applyComposition(auth, postId,
                    new CompositionApplyRequest(onlyValid)));
        } catch (CompositionBlockedException blocked) {
            print(session, new CompositionApplyResponse(List.of(), List.of(), List.of(), blocked.refused(),
                    blocked.findings().stream().map(KitCompositionFindingResponse::finding).toList()));
            throw blocked;
        }
        print(session, response);
        if (!response.refused().isEmpty()) {
            throw new CliException(CliException.BLOCKED, 0, "Blocked by findings",
                    "Some targets were refused: see the findings of severity ERROR");
        }
    }

    private void print(Session session, CompositionApplyResponse response) throws CliException {
        if (!options.table()) {
            session.output().printRaw(response);
            return;
        }
        Map<String, List<CompositionOutcomeResponse>> byAction = new LinkedHashMap<>();
        byAction.put("created", response.created());
        byAction.put("updated", response.updated());
        byAction.put("skipped", response.skipped());
        byAction.put("refused", response.refused());
        CompositionTables tables = tables(session);
        tables.outcomes(byAction);
        tables.findings(response.findings());
    }

    private static CompositionTables tables(Session session) throws CliException {
        return new CompositionTables(session.output(), AccountDirectory.load(session.api(), session.settings()));
    }

    private static List<String> listOf(List<String> values) {
        return values == null ? List.of() : values;
    }
}
