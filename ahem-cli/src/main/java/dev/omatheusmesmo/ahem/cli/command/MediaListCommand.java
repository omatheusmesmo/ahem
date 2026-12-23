package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "list", description = "List media assets")
public class MediaListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "page", description = "Zero-based page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<MediaAssetResponse> assets = session.api().call(session.settings(),
                (api, authorization) -> api.listMedia(authorization, page, size));
        session.output().printList(assets.stream().map(MediaUploadCommand::fields).toList());
    }
}
