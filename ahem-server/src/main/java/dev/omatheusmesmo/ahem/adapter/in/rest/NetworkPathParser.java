package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Locale;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.domain.Network;

final class NetworkPathParser {

    private NetworkPathParser() {
    }

    static Network parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResourceNotFoundException("Unknown network");
        }
        try {
            return Network.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            throw new ResourceNotFoundException("Unknown network: " + raw);
        }
    }
}
