package dev.omatheusmesmo.ahem.adapter.in.security;

import io.quarkiverse.bucket4j.runtime.resolver.ConstantResolver;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The Bucket4j extension loads the identity resolver of every bucket by class name with the context class
 * loader. The default is {@link ConstantResolver}, and {@link ClientAddressPrefixResolver} is named by the
 * {@code @RateLimited} annotations. The native image keeps neither unless they are registered.
 */
@RegisterForReflection(targets = { ConstantResolver.class, ClientAddressPrefixResolver.class })
final class RateLimitReflection {

    private RateLimitReflection() {
    }
}
