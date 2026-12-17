package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Locale;

import jakarta.ws.rs.NotFoundException;

import dev.omatheusmesmo.ahem.domain.Network;

final class NetworkPathParser {

    private NetworkPathParser() {
    }

    static Network parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new NotFoundException("Unknown network");
        }
        try {
            return Network.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            throw new NotFoundException("Unknown network: " + raw);
        }
    }
}
