package io.github.omatheusmesmo.ahem.application;

import java.time.Clock;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Reserve;
import jakarta.inject.Singleton;

/**
 * The only source of the current time. A test replaces it by declaring another {@link Clock} bean.
 */
@ApplicationScoped
public class ClockProducer {

    @Produces
    @Singleton
    @Reserve
    @Priority(0)
    Clock clock() {
        return Clock.systemUTC();
    }
}
