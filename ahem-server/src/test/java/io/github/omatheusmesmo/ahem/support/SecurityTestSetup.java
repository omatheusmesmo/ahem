package io.github.omatheusmesmo.ahem.support;

import io.quarkus.test.common.TestResourceScope;
import io.quarkus.test.common.WithTestResource;

/**
 * Applies {@link SecurityTestResource} to every test of the module, so that they all share one
 * application.
 */
@WithTestResource(value = SecurityTestResource.class, scope = TestResourceScope.GLOBAL)
public final class SecurityTestSetup {

    private SecurityTestSetup() {
    }
}
