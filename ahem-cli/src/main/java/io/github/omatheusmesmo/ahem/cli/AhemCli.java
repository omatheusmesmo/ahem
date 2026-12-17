package io.github.omatheusmesmo.ahem.cli;

import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;

@QuarkusMain
public class AhemCli implements QuarkusApplication {

    private final CliConfig config;

    public AhemCli(CliConfig config) {
        this.config = config;
    }

    @Override
    public int run(String... args) {
        System.out.println(config.version());
        return 0;
    }
}
