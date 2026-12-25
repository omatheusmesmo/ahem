package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.kit.KitAccountBinding;
import dev.omatheusmesmo.ahem.kit.KitCompositionDescriptor;
import dev.omatheusmesmo.ahem.kit.KitCompositionTarget;
import dev.omatheusmesmo.ahem.kit.KitDescriptor;
import dev.omatheusmesmo.ahem.kit.KitItemDescriptor;
import dev.omatheusmesmo.ahem.kit.KitMediaRef;
import dev.omatheusmesmo.ahem.kit.KitPostDescriptor;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitPublicationDescriptor;
import dev.omatheusmesmo.ahem.kit.KitScanResult;
import dev.omatheusmesmo.ahem.kit.KitSeriesDescriptor;

@CommandDefinition(generateHelp = true, name = "scan", description = "Scan a local kit and print its descriptor")
public class KitScanCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Directory of the kit to scan")
    String directory;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Path root = Path.of(requireDirectory()).toAbsolutePath().normalize();
        KitScanResult result;
        try {
            result = LocalKit.scan(root);
        } catch (IOException e) {
            throw CliException.usage("Cannot scan kit: " + e.getMessage());
        }
        if (options.table()) {
            printTable(result);
        } else {
            session.output().print(toMap(result));
        }
    }

    private static Map<String, Object> toMap(KitScanResult result) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("descriptor", toDescriptorMap(result.descriptor()));
        out.put("problems", result.problems().stream().map(KitScanCommand::toProblemMap).toList());
        return out;
    }

    private static Map<String, Object> toDescriptorMap(KitDescriptor descriptor) {
        KitSeriesDescriptor series = descriptor.series();
        Map<String, Object> seriesMap = new LinkedHashMap<>();
        seriesMap.put("slug", series.slug());
        seriesMap.put("title", series.title());
        seriesMap.put("timezone", series.timezone());
        seriesMap.put("aiGenerated", series.aiGenerated());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("series", seriesMap);
        out.put("posts", descriptor.posts().stream().map(KitScanCommand::toPostMap).toList());
        out.put("accounts", descriptor.accounts().stream().map(KitScanCommand::toAccountMap).toList());
        return out;
    }

    private static Map<String, Object> toPostMap(KitPostDescriptor post) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kitFolder", post.kitFolder());
        out.put("ordinal", post.ordinal());
        out.put("slug", post.slug());
        out.put("title", post.title());
        out.put("plannedDate", post.plannedDate() == null ? null : post.plannedDate().toString());
        out.put("aiGenerated", post.aiGenerated());
        out.put("publications", post.publications().stream().map(KitScanCommand::toPublicationMap).toList());
        if (post.composition() != null) {
            out.put("composition", toCompositionMap(post.composition()));
        }
        return out;
    }

    private static Map<String, Object> toCompositionMap(KitCompositionDescriptor composition) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("title", composition.title());
        out.put("text", composition.text());
        out.put("media", composition.media().stream().map(KitScanCommand::toMediaMap).toList());
        out.put("networks", composition.targets().stream().map(KitCompositionTarget::network).toList());
        return out;
    }

    private static Map<String, Object> toPublicationMap(KitPublicationDescriptor publication) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kitFolder", publication.kitFolder());
        out.put("folderOrder", publication.folderOrder());
        out.put("format", publication.format().name());
        out.put("scheduledTime", publication.scheduledTime() == null ? null : publication.scheduledTime().toString());
        out.put("aiGenerated", publication.aiGenerated());
        if (publication.format().youTube()) {
            out.put("madeForKids", publication.madeForKids());
        }
        out.put("items", publication.items().stream().map(KitScanCommand::toItemMap).toList());
        return out;
    }

    private static Map<String, Object> toItemMap(KitItemDescriptor item) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("position", item.position());
        out.put("title", item.title());
        out.put("text", item.text());
        out.put("media", item.media().stream().map(KitScanCommand::toMediaMap).toList());
        return out;
    }

    private static Map<String, Object> toMediaMap(KitMediaRef media) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("relativePath", media.relativePath());
        out.put("sha256", media.sha256());
        out.put("fileName", media.fileName());
        return out;
    }

    private static Map<String, Object> toAccountMap(KitAccountBinding account) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("network", account.network());
        out.put("handle", account.handle());
        return out;
    }

    private static Map<String, Object> toProblemMap(KitProblem problem) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", problem.kind() == null ? null : problem.kind().name());
        out.put("path", problem.path());
        out.put("message", problem.message());
        return out;
    }

    private String requireDirectory() throws CliException {
        if (directory == null || directory.isBlank()) {
            throw CliException.usage("Pass the kit directory");
        }
        return directory.strip();
    }

    private static String audience(KitPublicationDescriptor publication) {
        return publication.format().youTube() ? YouTubeApproval.label(publication.madeForKids()) : "";
    }

    private static void printTable(KitScanResult result) {
        KitSeriesDescriptor series = result.descriptor().series();
        System.out.println("series  slug=" + series.slug() + "  title=" + series.title()
                + "  timezone=" + series.timezone());
        for (KitPostDescriptor post : result.descriptor().posts()) {
            System.out.println("post  " + post.ordinal() + "  " + post.kitFolder() + "  " + post.title());
            for (KitPublicationDescriptor publication : post.publications()) {
                System.out.println("  publication  " + publication.format().name() + "  " + publication.kitFolder()
                        + "  items=" + publication.items().size()
                        + audience(publication));
            }
            if (post.composition() != null) {
                System.out.println("  composition  " + post.composition().targets().stream()
                        .map(KitCompositionTarget::network)
                        .collect(Collectors.joining(",")));
            }
        }
        for (KitProblem problem : result.problems()) {
            System.out.println("problem  " + problem.kind().name() + "  " + problem.path() + "  "
                    + problem.message());
        }
    }
}
