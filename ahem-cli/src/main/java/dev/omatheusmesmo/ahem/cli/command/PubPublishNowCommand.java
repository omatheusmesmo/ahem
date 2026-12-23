package dev.omatheusmesmo.ahem.cli.command;

import java.time.ZoneOffset;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "publish-now", description = "Publish an approved publication now, once the server's cancel window ends")
public class PubPublishNowCommand extends AhemCommand {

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
        PublicationResponse current = session.api().call(session.settings(),
                (api, auth) -> api.publication(auth, publicationId));
        if (!"APPROVED".equals(current.status())) {
            throw CliException.usage("publish-now takes an approved publication and this one is " + current.status()
                    + ". Review and approve it first: ahem pub approve " + publicationId);
        }
        PublicationResponse publication = session.api().call(session.settings(),
                (api, auth) -> api.publishNow(auth, publicationId, current.version()));
        session.output().print(PubCommand.fields(publication, ZoneOffset.UTC, options.table()));
        System.err.println("Publish now accepted for " + publication.network() + " publication " + publication.id()
                + ". It is sent when the server's cancel window ends (2 minutes by default)."
                + " To stop it: ahem pub cancel " + publication.id());
    }
}
