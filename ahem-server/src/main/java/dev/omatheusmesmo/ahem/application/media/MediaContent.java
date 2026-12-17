package dev.omatheusmesmo.ahem.application.media;

import java.nio.file.Path;

import dev.omatheusmesmo.ahem.domain.MediaAsset;

public record MediaContent(MediaAsset asset, Path file) {
}
