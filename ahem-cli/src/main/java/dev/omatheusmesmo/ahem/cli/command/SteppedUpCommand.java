package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

/**
 * A change the server may ask an authenticator code for, sent through {@link StepUp}.
 */
abstract class SteppedUpCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }
}
