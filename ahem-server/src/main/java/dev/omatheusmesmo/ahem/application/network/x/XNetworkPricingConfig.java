package dev.omatheusmesmo.ahem.application.network.x;

import java.math.BigDecimal;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.networks.x")
public interface XNetworkPricingConfig {

    PriceConfig price();

    Optional<BigDecimal> monthlyBudget();

    interface PriceConfig {

        @WithDefault("0.015")
        BigDecimal post();

        @WithDefault("0.20")
        BigDecimal postWithUrl();

        @WithDefault("0.001")
        BigDecimal postRead();

        @WithDefault("0.005")
        BigDecimal read();
    }
}
