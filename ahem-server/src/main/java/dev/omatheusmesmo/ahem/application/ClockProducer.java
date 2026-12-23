package dev.omatheusmesmo.ahem.application;

import java.time.Clock;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Reserve;
import jakarta.inject.Singleton;

import io.quarkus.arc.Unremovable;

/**
 * The only source of the current time. A test replaces it by declaring another {@link Clock} bean.
 */
@ApplicationScoped
@Unremovable
public class ClockProducer {

    private final TestBuildConfig testBuildConfig;

    public ClockProducer(TestBuildConfig testBuildConfig) {
        this.testBuildConfig = testBuildConfig;
    }

    @Produces
    @Singleton
    @Reserve
    @Priority(0)
    Clock clock() {
        return Clock.systemUTC();
    }

    boolean clockControlEnabled() {
        return testBuildConfig.clockControl().enabled();
    }
}
