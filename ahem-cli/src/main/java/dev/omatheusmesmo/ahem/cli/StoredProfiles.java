package dev.omatheusmesmo.ahem.cli;

import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

@JqMapped
public record StoredProfiles(List<StoredProfile> profiles) {
}
