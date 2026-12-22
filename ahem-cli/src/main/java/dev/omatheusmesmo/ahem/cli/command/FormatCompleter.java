package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class FormatCompleter extends ValuesCompleter {

    public static final List<String> VALUES = List.of(
            "X_THREAD",
            "LINKEDIN_DOCUMENT",
            "LINKEDIN_VIDEO",
            "LINKEDIN_POST",
            "INSTAGRAM_CAROUSEL",
            "INSTAGRAM_REEL",
            "INSTAGRAM_IMAGE",
            "YOUTUBE_SHORT",
            "YOUTUBE_VIDEO");

    public FormatCompleter() {
        super(VALUES);
    }
}
