package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.AuditEventResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "audit", description = "List security audit events")
public class AuditCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "page", description = "Page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<AuditEventResponse> events = session.api().call(session.settings(),
                (api, authorization) -> api.audit(authorization, page, size));
        session.output().printList(events.stream().map(AuditCommand::fields).toList());
    }

    private static Map<String, Object> fields(AuditEventResponse event) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", event.id().toString());
        fields.put("at", event.at() == null ? null : event.at().toString());
        fields.put("actor", event.actor());
        fields.put("actorType", event.actorType());
        fields.put("action", event.action());
        fields.put("target", event.target());
        fields.put("outcome", event.outcome());
        fields.put("clientAddress", event.clientAddress());
        return fields;
    }
}
