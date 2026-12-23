package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.WebSessionResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "list", description = "List active web sessions")
public class SessionsListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "user-id", description = "Only the sessions of this user")
    String userId;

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
        UUID user = userId == null ? null : KeysCommand.parseId(userId);
        List<WebSessionResponse> sessions = session.api().call(session.settings(),
                (api, authorization) -> api.sessions(authorization, user, page, size));
        session.output().printList(sessions.stream().map(SessionsListCommand::fields).toList());
    }

    private static Map<String, Object> fields(WebSessionResponse row) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", row.id().toString());
        fields.put("username", row.username());
        fields.put("createdAt", String.valueOf(row.createdAt()));
        fields.put("lastSeenAt", String.valueOf(row.lastSeenAt()));
        fields.put("signInAddress", row.signInAddress());
        fields.put("lastSeenAddress", row.lastSeenAddress());
        fields.put("userAgent", row.userAgent());
        return fields;
    }
}
