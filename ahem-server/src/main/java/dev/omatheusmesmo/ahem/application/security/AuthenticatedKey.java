package dev.omatheusmesmo.ahem.application.security;

import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.AppUser;

/** An API key that was presented and verified, with the current state of its owner. */
public record AuthenticatedKey(ApiKey key, AppUser owner) {
}
