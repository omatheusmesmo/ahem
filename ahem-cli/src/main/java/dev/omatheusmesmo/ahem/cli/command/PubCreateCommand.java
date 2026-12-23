package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "create", description = "Create a draft publication")
public class PubCreateCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "account", description = "Connected account id", required = true)
    String account;

    @Option(name = "format", description = "Publication format", required = true, completer = FormatCompleter.class)
    String format;

    @Option(name = "text-file", description = "Path to the post text file", required = true)
    String textFile;

    @Option(name = "title-file", description = "Optional path to the post title file")
    String titleFile;

    @OptionList(name = "alt-text-file", description = "Optional alt text files: one for a single image "
            + "(INSTAGRAM_IMAGE, LINKEDIN_POST), or one for each --media image of a LINKEDIN_POST, in order")
    List<String> altTextFiles;

    @OptionList(name = "media", description = "Media file paths to upload and attach")
    List<String> media;

    @Option(name = "ai-generated", hasValue = false, description = "Mark the publication as AI generated")
    boolean aiGenerated;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID accountId = parseAccountId(account);
        if (format == null || format.isBlank()) {
            throw CliException.usage("--format is required");
        }
        String text = readFile(textFile, "--text-file");
        String title = titleFile == null || titleFile.isBlank() ? null : readFile(titleFile, "--title-file").strip();
        List<String> altTexts = readAltTexts(altTextFiles);
        List<Path> mediaPaths = resolveMediaPaths(media);
        if (altTexts.size() > 1 && altTexts.size() != mediaPaths.size()) {
            throw CliException.usage("Pass one --alt-text-file, or one for each --media file");
        }
        String altText = altTexts.size() == 1 ? altTexts.getFirst() : null;

        List<PublicationMediaRequest> attachments = new ArrayList<>();
        int position = 0;
        for (Path path : mediaPaths) {
            MediaAssetResponse asset = session.api().call(session.settings(),
                    (api, auth) -> api.upload(auth, path.toFile()));
            String mediaAltText = altTexts.size() > 1 ? altTexts.get(position) : null;
            attachments.add(new PublicationMediaRequest(asset.id(), position++, "PRIMARY", mediaAltText));
        }

        PublicationCreateRequest request = new PublicationCreateRequest(
                null,
                accountId,
                format.strip().toUpperCase(Locale.ROOT),
                null,
                aiGenerated,
                List.of(new PublicationItemRequest(0, title, text, attachments, altText)));
        PublicationResponse created = session.api().call(session.settings(),
                (api, auth) -> api.createPublication(auth, request));
        session.output().print(PubCommand.fields(created, ZoneOffset.UTC, options.table()));
    }

    private static UUID parseAccountId(String value) throws CliException {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw CliException.usage("Invalid account id: " + value);
        }
    }

    private static List<String> readAltTexts(List<String> files) throws CliException {
        if (files == null) {
            return List.of();
        }
        List<String> texts = new ArrayList<>();
        for (String file : files) {
            texts.add(readFile(file, "--alt-text-file").strip());
        }
        return texts;
    }

    private static String readFile(String file, String flag) throws CliException {
        if (file == null || file.isBlank()) {
            throw CliException.usage(flag + " is required");
        }
        Path path = path(file);
        if (!Files.isRegularFile(path)) {
            throw CliException.usage("Not a regular file: " + file);
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw CliException.usage("Cannot read " + file + ": " + e.getMessage());
        }
    }

    private static List<Path> resolveMediaPaths(List<String> files) throws CliException {
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        List<Path> resolved = new ArrayList<>();
        for (String file : files) {
            Path path = path(file);
            if (!Files.isRegularFile(path)) {
                throw CliException.usage("Not a regular file: " + file);
            }
            resolved.add(path);
        }
        return resolved;
    }

    private static Path path(String file) throws CliException {
        try {
            return Path.of(file);
        } catch (RuntimeException e) {
            throw CliException.usage("Invalid file path: " + file);
        }
    }
}
