package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserMeResponse;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        TokenResponse.class,
        UserMeResponse.class,
        UserData.class
})
final class XApiReflection {
    private XApiReflection() {
    }
}
