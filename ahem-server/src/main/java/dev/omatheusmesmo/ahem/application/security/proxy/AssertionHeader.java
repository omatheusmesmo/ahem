package dev.omatheusmesmo.ahem.application.security.proxy;

import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.runtime.annotations.RegisterForReflection;

@JqMapped
@RegisterForReflection
record AssertionHeader(String alg, String kid, List<String> crit) {
}
