package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "list", description = "List connected social accounts")
public class AccountsListCommand extends AhemCommand {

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
        List<AccountResponse> accounts = session.api().call(session.settings(),
                (api, authorization) -> api.accounts(authorization, page, size));
        session.output().printList(accounts.stream().map(AccountsCommand::fields).toList());
    }
}
