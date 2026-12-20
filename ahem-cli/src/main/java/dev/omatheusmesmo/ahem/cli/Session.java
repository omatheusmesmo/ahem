package dev.omatheusmesmo.ahem.cli;

public record Session(Settings settings, ApiGateway api, CliOutput output, SettingsStore store) {
}
