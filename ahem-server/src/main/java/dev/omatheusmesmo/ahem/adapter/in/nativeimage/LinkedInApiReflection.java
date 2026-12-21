package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInAnalyticsApiClient.AnalyticsElement;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInAnalyticsApiClient.AnalyticsResponse;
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
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideoSession;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideoSession.UploadInstruction;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.FinalizeVideoUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.FinalizeVideoUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadValue;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.VideoStatusResponse;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        TokenResponse.class,
        UserInfoResponse.class,
        InitializeUploadRequest.class,
        InitializeUploadInner.class,
        InitializeUploadResponse.class,
        InitializeUploadValue.class,
        InitializeVideoUploadRequest.class,
        InitializeVideoUploadInner.class,
        InitializeVideoUploadResponse.class,
        InitializeVideoUploadValue.class,
        LinkedInVideosApiClient.UploadInstruction.class,
        FinalizeVideoUploadRequest.class,
        FinalizeVideoUploadInner.class,
        VideoStatusResponse.class,
        LinkedInVideoSession.class,
        UploadInstruction.class,
        CreatePostRequest.class,
        Distribution.class,
        Content.class,
        MediaContent.class,
        AnalyticsResponse.class,
        AnalyticsElement.class
})
final class LinkedInApiReflection {

    private LinkedInApiReflection() {
    }
}
