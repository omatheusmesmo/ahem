package dev.omatheusmesmo.ahem.support;

import java.util.function.Supplier;

import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import io.quarkus.arc.Arc;

/**
 * For the lines of a test that arrange or check rows themselves. Each use is explicit, so that the work under test
 * next to it still runs with the scope that production gives it.
 */
public final class Rows {

    private Rows() {
    }

    public static <T> T across(Supplier<T> work) {
        return scope().acrossOwners(work::get);
    }

    public static void across(Runnable work) {
        across(() -> {
            work.run();
            return null;
        });
    }

    private static OwnerScope scope() {
        return Arc.container().instance(OwnerScope.class).get();
    }
}
