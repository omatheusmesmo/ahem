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

    @Option(name = "ai-generated", description = "Set AI-generated disclosure flag: true or false")
    String aiGenerated;

    @Option(name = YouTubeApproval.OPTION, description = "Declare whether a YouTube publication is made for kids: true or false")
    String madeForKids;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID publicationId = PubCommand.parseId(id);
        if (aiGenerated == null && madeForKids == null) {
            throw CliException.usage("Pass --ai-generated, --made-for-kids or both");
        }
        Boolean flag = aiGenerated == null ? null : parseBoolean(aiGenerated);
        Boolean audience = YouTubeApproval.declaration(madeForKids);
        PublicationResponse current = session.api().call(session.settings(),
                (api, auth) -> api.publication(auth, publicationId));
        String ifMatch = "\"" + current.version() + "\"";
        PublicationResponse updated = session.api().call(session.settings(),
                (api, auth) -> api.updatePublication(auth, ifMatch, publicationId,
                        new PublicationUpdateRequest(null, flag, audience, null)));
        session.output().print(PubCommand.fields(updated, ZoneOffset.UTC, options.table()));
    }

    private static boolean parseBoolean(String value) throws CliException {
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw CliException.usage("--ai-generated must be true or false");
    }
}
