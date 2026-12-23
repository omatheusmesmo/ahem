package dev.omatheusmesmo.ahem.application.tenancy;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;

@AcrossOwners
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 100)
class AcrossOwnersInterceptor {

    private final OwnerScope scope;

    AcrossOwnersInterceptor(OwnerScope scope) {
        this.scope = scope;
    }

    @AroundInvoke
    Object around(InvocationContext context) throws Exception {
        return scope.<Object, Exception> acrossOwners(context::proceed);
    }
}
