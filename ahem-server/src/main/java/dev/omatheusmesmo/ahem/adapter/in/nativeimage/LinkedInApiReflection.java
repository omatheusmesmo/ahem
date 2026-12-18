package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInUserInfoApiClient.UserInfoResponse;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        TokenResponse.class,
        UserInfoResponse.class
})
final class LinkedInApiReflection {

    private LinkedInApiReflection() {
    }
}
