package io.github.omatheusmesmo.ahem.cli;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;

@QuarkusMain
public class AhemCli implements QuarkusApplication {

    private final String version;

    public AhemCli(@ConfigProperty(name = "quarkus.application.version") String version) {
        this.version = version;
    }

    @Override
    public int run(String... args) {
        System.out.println(version);
        return 0;
    }
}
