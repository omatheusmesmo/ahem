package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class NetworkCompleter extends ValuesCompleter {

    public static final List<String> VALUES = List.of("x", "linkedin", "instagram", "youtube");

    public NetworkCompleter() {
        super(VALUES);
    }
}
