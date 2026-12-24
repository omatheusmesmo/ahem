package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import dev.omatheusmesmo.ahem.domain.Secret;

/** A stored token together with the Graph host that accepts it. */
record InstagramAccess(InstagramGraphApiClient api, Secret secret) {

    String token() {
        return secret.reveal();
    }
}
