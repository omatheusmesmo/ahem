package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "delete", generateHelp = true, description = "Delete a user and everything they own, for good")
public class UsersDeleteCommand extends SteppedUpCommand {

    private static final int PAGE_SIZE = 100;
    private static final String WHAT_IS_REMOVED = "This removes the user, their connected accounts (tokens revoked "
            + "where the network allows), media, series, publications, tasks, developer apps and settings. Audit events "
            + "and what is already published stay. It cannot be undone.";

    @Argument(description = "User id, as shown by admin users list")
    String id;

    @Option(name = "yes", hasValue = false, description = "Do not ask to type the user name")
    boolean yes;

    @Override
    protected void run(Session session) throws CliException {
        UUID userId = KeysCommand.parseId(id);
        Console console = System.console();
        if (!yes && (console == null || !console.isTerminal())) {
            throw CliException.usage("Refusing to delete a user without a TTY; pass --yes to confirm");
        }
        System.err.println(WHAT_IS_REMOVED);
        if (!yes && !confirmed(username(session, userId), prompt -> console.readLine("%s", prompt))) {
            Map<String, Object> aborted = new LinkedHashMap<>();
            aborted.put("id", userId.toString());
            aborted.put("deleted", false);
            session.output().print(aborted);
            return;
        }
        int status = StepUp.send(totp, code -> session.api().call(session.settings(), (api, authorization) -> {
            try (RestResponse<Void> response = api.deleteUser(authorization, code, userId)) {
                return response.getStatus();
            }
        }));
        session.output().print(outcome(userId, status));
    }

    static boolean confirmed(String username, UnaryOperator<String> ask) {
        String typed = ask.apply("Type the user name \"" + username + "\" to delete this user: ");
        return typed != null && typed.strip().equals(username);
    }

    private static String username(Session session, UUID userId) throws CliException {
        for (int page = 0;; page++) {
            int current = page;
            List<UserResponse> users = session.api().call(session.settings(),
                    (api, authorization) -> api.users(authorization, current, PAGE_SIZE));
            for (UserResponse user : users) {
                if (userId.equals(user.id())) {
                    return user.username();
                }
            }
            if (users.size() < PAGE_SIZE) {
                throw CliException.usage("There is no user " + userId);
            }
        }
    }

    private static Map<String, Object> outcome(UUID userId, int status) {
        boolean done = status != RestResponse.StatusCode.ACCEPTED;
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", userId.toString());
        fields.put("deleted", done);
        if (!done) {
            fields.put("status", "DELETING");
            fields.put("next", "Deletion goes on in the background. `ahem admin users list` shows DELETING until the "
                    + "user is gone; delete again to retry at once.");
        }
        return fields;
    }
}
