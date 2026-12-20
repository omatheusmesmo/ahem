package dev.omatheusmesmo.ahem.application;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.api.InfoResponse;

@ApplicationScoped
public class InfoService {

    private final InfoConfig config;

    public InfoService(InfoConfig config) {
        this.config = config;
    }

    public InfoResponse info() {
        return new InfoResponse(config.name(), config.version(), config.buildTime(), config.commit(),
                config.sourceUrl());
    }
}
