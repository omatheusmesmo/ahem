package dev.omatheusmesmo.ahem.application.tenancy;

import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.TenantSession;

/**
 * The only way to read or write rows that do not belong to the signed in user. The row level security policies
 * of the database follow it, and it lasts exactly as long as the call it wraps: threads started from inside
 * do not inherit it.
 * <p>
 * Work that has no signed in user sees no user owned row until it names whom it runs for.
 * {@code OwnerScopeUsageTest} lists every place that does, so that adding one is a deliberate act.
 */
@ApplicationScoped
public class OwnerScope {

    private static final ScopedValue<Tenant> CURRENT = ScopedValue.newInstance();

    private final TenantSession session;

    public OwnerScope(TenantSession session) {
        this.session = session;
    }

    public static Optional<Tenant> current() {
        return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
    }

    /** Runs the work as the given user, who need not be the one signed in. */
    public <T, X extends Throwable> T actingAs(UUID owner, ScopedValue.CallableOp<T, X> work) throws X {
        return call(Tenant.of(owner), work);
    }

    /** Runs the work with the rows of every user visible. */
    public <T, X extends Throwable> T acrossOwners(ScopedValue.CallableOp<T, X> work) throws X {
        return call(Tenant.everyOwner(), work);
    }

    private <T, X extends Throwable> T call(Tenant tenant, ScopedValue.CallableOp<T, X> work) throws X {
        session.flush();
        boolean completed = false;
        try {
            T result = ScopedValue.where(CURRENT, tenant).<T, X> call(() -> {
                session.apply();
                T value = work.call();
                session.flush();
                return value;
            });
            completed = true;
            return result;
        } finally {
            restore(completed);
        }
    }

    private void restore(boolean completed) {
        try {
            session.apply();
        } catch (RuntimeException failure) {
            session.abandon();
            if (completed) {
                throw failure;
            }
        }
    }
}
