package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class StatusCompleter extends ValuesCompleter {

    public static final List<String> VALUES = List.of(
            "DRAFT",
            "SCHEDULED",
            "APPROVED",
            "PUBLISHING",
            "PUBLISHED",
            "FAILED",
            "NEEDS_ATTENTION",
            "CANCELLED");

    public StatusCompleter() {
        super(VALUES);
    }
}
