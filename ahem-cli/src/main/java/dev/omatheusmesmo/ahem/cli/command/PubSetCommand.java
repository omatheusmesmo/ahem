package dev.omatheusmesmo.ahem.cli.command;

import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "set", description = "Update flags on a draft or scheduled publication")
public class PubSetCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Publication id")
    String id;

    @Option(name = "ai-generated", description = "Set AI-generated disclosure flag: true or false", required = true)
    String aiGenerated;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID publicationId = PubCommand.parseId(id);
        boolean flag = parseBoolean(aiGenerated);
        PublicationResponse current = session.api().call(session.settings(),
                (api, auth) -> api.publication(auth, publicationId));
        String ifMatch = "\"" + current.version() + "\"";
        PublicationResponse updated = session.api().call(session.settings(),
                (api, auth) -> api.updatePublication(auth, ifMatch, publicationId,
                        new PublicationUpdateRequest(null, flag, null)));
        session.output().print(PubCommand.fields(updated, ZoneOffset.UTC, options.table()));
    }

    private static boolean parseBoolean(String value) throws CliException {
        String normalized = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw CliException.usage("--ai-generated must be true or false");
    }
}
