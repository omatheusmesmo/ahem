package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.Command;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;

import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.CliOutput;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;
import dev.omatheusmesmo.ahem.cli.SettingsStore;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Arc;

abstract class AhemCommand implements Command<CommandInvocation> {

    protected abstract GlobalOptions options();

    protected abstract void run(Session session) throws CliException;

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        GlobalOptions options = options();
        JqMapper mapper = bean(JqMapper.class);
        CliOutput output;
        try {
            output = new CliOutput(mapper, options.table(), options.pretty());
        } catch (CliException e) {
            new CliOutput(mapper, false, false).error(e);
            return CommandResult.valueOf(e.exitCode());
        }
        try {
            run(new Session(bean(SettingsResolver.class).resolve(options.server(), options.apiKey()),
                    bean(ApiGateway.class), output, bean(SettingsStore.class)));
            return CommandResult.SUCCESS;
        } catch (CliException e) {
            output.error(e);
            return CommandResult.valueOf(e.exitCode());
        }
    }

    private static <T> T bean(Class<T> type) {
        return Arc.container().instance(type).get();
    }
}
