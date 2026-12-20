package dev.omatheusmesmo.ahem.cli;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

@JqMapped
public record StoredSettings(String server, String apiKey) {
}
