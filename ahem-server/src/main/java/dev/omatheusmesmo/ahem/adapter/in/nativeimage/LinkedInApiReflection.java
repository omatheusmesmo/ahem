package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInDocumentsApiClient.InitializeUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInDocumentsApiClient.InitializeUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInDocumentsApiClient.InitializeUploadResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInDocumentsApiClient.InitializeUploadValue;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Content;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.CreatePostRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Distribution;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.MediaContent;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInUserInfoApiClient.UserInfoResponse;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        TokenResponse.class,
        UserInfoResponse.class,
        InitializeUploadRequest.class,
        InitializeUploadInner.class,
        InitializeUploadResponse.class,
        InitializeUploadValue.class,
        CreatePostRequest.class,
        Distribution.class,
        Content.class,
        MediaContent.class
})
final class LinkedInApiReflection {

    private LinkedInApiReflection() {
    }
}
