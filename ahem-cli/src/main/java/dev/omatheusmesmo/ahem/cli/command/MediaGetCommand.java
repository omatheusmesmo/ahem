package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "get", description = "Show a media asset by id")
public class MediaGetCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Media asset id")
    String id;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID assetId = id();
        MediaAssetResponse asset = session.api().call(session.settings(),
                (api, authorization) -> api.media(authorization, assetId));
        session.output().print(MediaUploadCommand.fields(asset));
    }

    private UUID id() throws CliException {
        try {
            return UUID.fromString(id);
        } catch (RuntimeException e) {
            throw CliException.usage("Invalid media asset id: " + id);
        }
    }
}
