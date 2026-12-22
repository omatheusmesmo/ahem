package dev.omatheusmesmo.ahem.cli.command;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.InvitationResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;

@CommandDefinition(name = "list", generateHelp = true, description = "List invitations and their state")
public class InvitationsListCommand extends PagedListCommand<InvitationResponse> {

    @Override
    protected List<InvitationResponse> fetch(AhemApi api, String authorization, int page, int size) {
        return api.invitations(authorization, page, size);
    }

    @Override
    protected Map<String, Object> row(InvitationResponse item) {
        return fields(item);
    }

    private static Map<String, Object> fields(InvitationResponse invitation) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", invitation.id().toString());
        fields.put("email", invitation.email());
        fields.put("role", invitation.role());
        fields.put("state", invitation.state());
        fields.put("createdAt", instant(invitation.createdAt()));
        fields.put("expiresAt", instant(invitation.expiresAt()));
        fields.put("acceptedAt", instant(invitation.acceptedAt()));
        fields.put("revokedAt", instant(invitation.revokedAt()));
        return fields;
    }

    private static String instant(Instant value) {
        return value == null ? null : value.toString();
    }
}
