package dev.omatheusmesmo.ahem.adapter.in.web;

import io.quarkus.runtime.annotations.RegisterForReflection;

/** One choice of the role a person grants to a client. */
@RegisterForReflection
public record RoleOption(String value, String label, boolean selected) {
}
