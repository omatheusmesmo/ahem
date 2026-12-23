package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.io.File;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInImagesApiClient.InitializeImageUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInImagesApiClient.InitializeImageUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInImagesApiClient.InitializeImageUploadValue;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Content;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.CreatePostRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Distribution;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.ImageContent;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.MediaContent;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.MultiImageContent;
import dev.omatheusmesmo.ahem.application.content.LinkedInCommentaryEscaper;
import dev.omatheusmesmo.ahem.application.network.linkedin.LinkedInNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Publishes a text post with no image, one image ({@code content.media}) or several
 * ({@code content.multiImage}): one upload step for each image, then the post.
 *
 * <p>
 * A member token cannot read posts, so an earlier attempt cannot be looked up. When a post creation that
 * was interrupted or retried is refused as duplicate content, the post LinkedIn names is the one that
 * earlier attempt created, and it is adopted.
 */
@ApplicationScoped
@Priority(0)
public class LinkedInPostPublisher implements PublisherPort {

    private static final Pattern DUPLICATE_OF = Pattern
            .compile("Content is a duplicate of (urn:li:(?:share|ugcPost):\\d+)");

    private final LinkedInImagesApiClient imagesApi;
    private final LinkedInPostsApiClient postsApi;
    private final LinkedInBinaryUploadClient uploadClient;
    private final PublishingAuth auth;
    private final LinkedInApiResponseHandler errors;
    private final LinkedInNetworkConfig linkedInConfig;
    private final MediaAssetRepository mediaAssets;
    private final MediaStore mediaStore;
    private final SocialAccountRepository accounts;
    private final String linkedInApiBaseUrl;

    LinkedInPostPublisher(
            @RestClient LinkedInImagesApiClient imagesApi,
            @RestClient LinkedInPostsApiClient postsApi,
            @RestClient LinkedInBinaryUploadClient uploadClient,
            PublishingAuth auth,
            LinkedInApiResponseHandler errors,
            LinkedInNetworkConfig linkedInConfig,
            MediaAssetRepository mediaAssets,
            MediaStore mediaStore,
            SocialAccountRepository accounts,
            @ConfigProperty(name = "quarkus.rest-client.linkedin-api.url") String linkedInApiBaseUrl) {
        this.imagesApi = imagesApi;
        this.postsApi = postsApi;
        this.uploadClient = uploadClient;
        this.auth = auth;
        this.errors = errors;
        this.linkedInConfig = linkedInConfig;
        this.mediaAssets = mediaAssets;
        this.mediaStore = mediaStore;
        this.accounts = accounts;
        this.linkedInApiBaseUrl = linkedInApiBaseUrl;
    }

    @Override
    public Network network() {
        return Network.LINKEDIN;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.LINKEDIN_POST);
    }

    @Override
    public List<String> plan(Publication publication) {
        List<String> actions = new ArrayList<>(IntStream.range(0, images(soleItem(publication)).size())
                .mapToObj(LinkedInImageStepAction::upload)
                .toList());
        actions.add(LinkedInImageStepAction.CREATE_POST);
        return List.copyOf(actions);
    }

    @Override
    public StepResult execute(StepContext context) {
        String action = context.step().action();
        try {
            if (LinkedInImageStepAction.CREATE_POST.equals(action)) {
                return createPost(context);
            }
            OptionalInt index = LinkedInImageStepAction.uploadIndex(action);
            if (index.isPresent()) {
                return uploadImage(context.publication(), index.getAsInt());
            }
            return new StepResult.Fatal("Unknown LinkedIn image step action: " + action);
        } catch (WebApplicationException failure) {
            return explain(errors.toStepResult(failure));
        } catch (UncheckedIOException io) {
            return new StepResult.Retryable("Image I/O failed");
        } catch (IllegalStateException missing) {
            return new StepResult.Fatal(missing.getMessage());
        }
    }

    private StepResult uploadImage(Publication publication, int index) {
        List<PublicationItemMedia> images = images(soleItem(publication));
        if (index >= images.size()) {
            return new StepResult.Fatal("LinkedIn image upload index out of range: " + index);
        }
        File file = imageFile(publication.ownerId(), images.get(index).mediaAssetId());
        SocialAccount account = accounts.findById(publication.ownerId(), publication.accountId()).orElseThrow();
        InitializeImageUploadRequest request = new InitializeImageUploadRequest(
                new InitializeImageUploadInner(account.externalId()));
        var response = auth.call(publication.accountId(), authorization -> imagesApi.initializeUpload(
                authorization,
                linkedInConfig.apiVersion(),
                LinkedInApiResponseHandler.restliProtocolVersion(),
                "initializeUpload",
                request));
        InitializeImageUploadValue value = response.value();
        if (value == null || value.image() == null || value.uploadUrl() == null) {
            return new StepResult.Fatal("LinkedIn initialize image upload returned incomplete data");
        }
        String uploadUrl = LinkedInUploadUrls.resolve(value.uploadUrl(), linkedInApiBaseUrl);
        auth.call(publication.accountId(), authorization -> {
            RestResponse<Void> uploaded = uploadClient.upload(uploadUrl, authorization, file);
            if (uploaded.getStatus() >= 400) {
                throw new WebApplicationException(Response.status(uploaded.getStatus()).build());
            }
            return null;
        });
        return StepResult.Done.of(value.image());
    }

    private StepResult createPost(StepContext context) {
        Publication publication = context.publication();
        PublicationItem item = soleItem(publication);
        SocialAccount account = accounts.findById(publication.ownerId(), publication.accountId()).orElseThrow();
        CreatePostRequest request = new CreatePostRequest(
                account.externalId(),
                LinkedInCommentaryEscaper.escape(item.text()),
                "PUBLIC",
                new Distribution("MAIN_FEED", List.of(), List.of()),
                "PUBLISHED",
                false,
                content(context, item));
        try {
            RestResponse<Void> response = auth.call(publication.accountId(), authorization -> postsApi.createPost(
                    authorization,
                    linkedInConfig.apiVersion(),
                    LinkedInApiResponseHandler.restliProtocolVersion(),
                    request));
            if (response.getStatus() >= 400) {
                throw new WebApplicationException(Response.status(response.getStatus()).build());
            }
            String postUrn = response.getHeaderString("x-restli-id");
            if (postUrn == null || postUrn.isBlank()) {
                return new StepResult.Fatal("LinkedIn post created without x-restli-id header");
            }
            return published(postUrn);
        } catch (WebApplicationException failure) {
            StepResult result = errors.toStepResult(failure);
            if (result instanceof StepResult.Fatal fatal && failure.getResponse().getStatus() == 422
                    && mayHaveBeenSent(context)) {
                Matcher duplicate = DUPLICATE_OF.matcher(fatal.reason());
                if (duplicate.find()) {
                    return published(duplicate.group(1));
                }
            }
            return explain(result);
        }
    }

    private Content content(StepContext context, PublicationItem item) {
        List<PublicationItemMedia> images = images(item);
        if (images.isEmpty()) {
            return null;
        }
        if (images.size() == 1) {
            String altText = images.getFirst().altText() != null ? images.getFirst().altText() : item.altText();
            return new Content(new MediaContent(null, uploadedUrn(context, 0), altText));
        }
        List<ImageContent> contents = IntStream.range(0, images.size())
                .mapToObj(index -> new ImageContent(uploadedUrn(context, index), images.get(index).altText()))
                .toList();
        return new Content(null, new MultiImageContent(contents));
    }

    private static String uploadedUrn(StepContext context, int index) {
        String action = LinkedInImageStepAction.upload(index);
        return context.steps().stream()
                .filter(step -> action.equals(step.action()))
                .map(PublicationStep::externalRef)
                .filter(urn -> urn != null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("LinkedIn post is missing an uploaded image"));
    }

    /**
     * The executor passes the steps as they were before it marked this one in progress, so a step that
     * already reads {@code IN_PROGRESS} there was interrupted during its call.
     */
    private static boolean mayHaveBeenSent(StepContext context) {
        PublicationStep current = context.step();
        return current.attempts() > 0 || context.steps().stream()
                .anyMatch(step -> step.id().equals(current.id())
                        && step.status() == PublicationStepStatus.IN_PROGRESS);
    }

    private static StepResult published(String postUrn) {
        return StepResult.Done.published(postUrn, null, postUrn, "https://www.linkedin.com/feed/update/" + postUrn);
    }

    private static StepResult explain(StepResult result) {
        if (result instanceof StepResult.Fatal fatal) {
            return new StepResult.Fatal("LinkedIn refused the post: " + fatal.reason()
                    + ". Change the text or images it names, or check that the app has the Share on LinkedIn product "
                    + "(w_member_social) and reconnect the account, then create a new publication");
        }
        return result;
    }

    private File imageFile(UUID ownerId, UUID mediaAssetId) {
        MediaAsset asset = mediaAssets.findById(ownerId, mediaAssetId)
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + mediaAssetId));
        return mediaStore.resolve(asset.storagePath())
                .map(Path::toFile)
                .orElseThrow(() -> new IllegalStateException("Media file missing for asset " + asset.id()));
    }

    private static List<PublicationItemMedia> images(PublicationItem item) {
        return item.media().stream()
                .filter(media -> media.role() == MediaRole.PRIMARY)
                .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                .toList();
    }

    private static PublicationItem soleItem(Publication publication) {
        return publication.items().stream()
                .min(Comparator.comparingInt(PublicationItem::position))
                .orElseThrow(() -> new IllegalStateException("LinkedIn post requires one item"));
    }
}
