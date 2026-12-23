package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "get", description = "Show one connected social account")
public class AccountsGetCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Account id")
    String id;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID accountId = AccountsCommand.parseId(id);
        AccountResponse account = session.api().call(session.settings(),
                (api, authorization) -> api.account(authorization, accountId));
        session.output().print(AccountsCommand.fields(account));
    }
}
