package dev.omatheusmesmo.ahem.cli.command;

import java.time.ZoneOffset;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "unapprove", description = "Move an approved publication back to scheduled")
public class PubUnapproveCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Publication id")
    String id;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID publicationId = PubCommand.parseId(id);
        PublicationResponse publication = session.api().call(session.settings(),
                (api, auth) -> api.unapprovePublication(auth, publicationId));
        session.output().print(PubCommand.fields(publication, ZoneOffset.UTC, options.table()));
    }
}
