package dev.omatheusmesmo.ahem.cli.command;

import java.math.BigDecimal;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.UserSettingsRequest;
import dev.omatheusmesmo.ahem.api.UserSettingsResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

/**
 * The server replaces the settings as a whole and never returns the webhook. So a budget left out is read back and
 * sent again, and a configured webhook is only replaced or removed on request.
 */
@CommandDefinition(name = "set", generateHelp = true, description = "Change your settings; what you leave out is kept, and a configured webhook must be sent again or removed")
public class SettingsSetCommand extends AhemCommand {

    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_SECRET_LENGTH = 512;

    @Mixin
    GlobalOptions options;

    @Option(name = "x-monthly-budget", description = "X spending limit per month in USD")
    String xMonthlyBudget;

    @Option(name = "no-x-budget", hasValue = false, description = "Remove your X budget")
    boolean noXBudget;

    @Option(name = "webhook-url-file", description = "File that holds the webhook address")
    String webhookUrlFile;

    @Option(name = "webhook-secret-file", description = "File that holds the secret that signs the deliveries")
    String webhookSecretFile;

    @Option(name = "remove-webhook", hasValue = false, description = "Remove your webhook")
    boolean removeWebhook;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        requireConsistentOptions();
        BigDecimal budget = budget(xMonthlyBudget);
        String url = webhookUrlFile == null ? null
                : SecretInput.fromFile(webhookUrlFile, MAX_URL_LENGTH, "webhook address");
        String secret = webhookSecretFile == null ? null
                : SecretInput.fromFile(webhookSecretFile, MAX_SECRET_LENGTH, "webhook secret");
        UserSettingsResponse current = session.api().call(session.settings(),
                (api, authorization) -> api.settings(authorization));
        if (current.webhookConfigured() && url == null && !removeWebhook) {
            throw CliException.usage("You have a webhook and the server never returns it: pass --webhook-url-file "
                    + "(and --webhook-secret-file) to keep one, or --remove-webhook");
        }
        BigDecimal wanted = budget != null || noXBudget ? budget : current.xMonthlyBudgetUsd();
        UserSettingsResponse saved = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, authorization) -> api.saveSettings(authorization, code,
                        new UserSettingsRequest(wanted, url, secret))));
        session.output().print(SettingsShowCommand.fields(saved));
    }

    private void requireConsistentOptions() throws CliException {
        if (xMonthlyBudget == null && !noXBudget && webhookUrlFile == null && !removeWebhook) {
            throw CliException.usage("Pass what to change: --x-monthly-budget, --no-x-budget, --webhook-url-file or "
                    + "--remove-webhook");
        }
        if (xMonthlyBudget != null && noXBudget || webhookUrlFile != null && removeWebhook) {
            throw CliException.usage("Pass either the new value or the option that removes it");
        }
        if (webhookSecretFile != null && webhookUrlFile == null) {
            throw CliException.usage("--webhook-secret-file needs --webhook-url-file");
        }
    }

    private static BigDecimal budget(String raw) throws CliException {
        if (raw == null) {
            return null;
        }
        try {
            return new BigDecimal(raw.strip());
        } catch (NumberFormatException invalid) {
            throw CliException.usage("--x-monthly-budget must be a number such as 12.50");
        }
    }
}
