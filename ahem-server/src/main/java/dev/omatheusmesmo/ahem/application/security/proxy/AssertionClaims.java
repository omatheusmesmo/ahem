package dev.omatheusmesmo.ahem.application.security.proxy;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * @param aud a string or a list of strings, as RFC 7519 allows both
 */
@JqMapped
@RegisterForReflection
record AssertionClaims(
        String iss,
        Object aud,
        Long exp,
        Long nbf,
        Long iat,
        String email,
        @JqName("common_name") String commonName) {
}
