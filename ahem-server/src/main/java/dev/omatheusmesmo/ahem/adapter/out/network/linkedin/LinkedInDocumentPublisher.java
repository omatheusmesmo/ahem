package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInDocumentsApiClient.InitializeUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInDocumentsApiClient.InitializeUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Content;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.CreatePostRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Distribution;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.MediaContent;
import dev.omatheusmesmo.ahem.application.content.LinkedInCommentaryEscaper;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.network.linkedin.LinkedInNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
@Priority(0)
public class LinkedInDocumentPublisher implements PublisherPort {

    private final LinkedInDocumentsApiClient documentsApi;
    private final LinkedInPostsApiClient postsApi;
    private final LinkedInBinaryUploadClient uploadClient;
    private final LinkedInPublishingAuth auth;
    private final LinkedInApiResponseHandler errors;
    private final LinkedInNetworkConfig linkedInConfig;
    private final MediaAssetRepository mediaAssets;
    private final MediaStore mediaStore;
    private final SocialAccountRepository accounts;
    private final MediaConfig mediaConfig;
    private final String linkedInApiBaseUrl;

    LinkedInDocumentPublisher(
            @RestClient LinkedInDocumentsApiClient documentsApi,
            @RestClient LinkedInPostsApiClient postsApi,
            @RestClient LinkedInBinaryUploadClient uploadClient,
            LinkedInPublishingAuth auth,
            LinkedInApiResponseHandler errors,
            LinkedInNetworkConfig linkedInConfig,
            MediaAssetRepository mediaAssets,
            MediaStore mediaStore,
            SocialAccountRepository accounts,
            MediaConfig mediaConfig,
            @ConfigProperty(name = "quarkus.rest-client.linkedin-api.url") String linkedInApiBaseUrl) {
        this.documentsApi = documentsApi;
        this.postsApi = postsApi;
        this.uploadClient = uploadClient;
        this.auth = auth;
        this.errors = errors;
        this.linkedInConfig = linkedInConfig;
        this.mediaAssets = mediaAssets;
        this.mediaStore = mediaStore;
        this.accounts = accounts;
        this.mediaConfig = mediaConfig;
        this.linkedInApiBaseUrl = linkedInApiBaseUrl;
    }

    @Override
    public Network network() {
        return Network.LINKEDIN;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.LINKEDIN_DOCUMENT);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of(LinkedInStepAction.INIT, LinkedInStepAction.UPLOAD, LinkedInStepAction.CREATE_POST);
    }

    @Override
    public StepResult execute(StepContext context) {
        Optional<String> action = LinkedInStepAction.parse(context.step().action());
        if (action.isEmpty()) {
            return new StepResult.Fatal("Unknown LinkedIn step action: " + context.step().action());
        }
        try {
            return switch (action.get()) {
                case LinkedInStepAction.INIT -> initializeUpload(context);
                case LinkedInStepAction.UPLOAD -> uploadDocument(context);
                case LinkedInStepAction.CREATE_POST -> createPost(context);
                default -> new StepResult.Fatal("Unknown LinkedIn step action: " + context.step().action());
            };
        } catch (WebApplicationException failure) {
            return errors.toStepResult(failure);
        } catch (IOException | UncheckedIOException io) {
            String message = io.getMessage() != null ? io.getMessage() : "Document I/O failed";
            return new StepResult.Retryable(message);
        } catch (RuntimeException failure) {
            if (failure instanceof IllegalStateException state) {
                return new StepResult.Fatal(state.getMessage());
            }
            throw failure;
        }
    }

    private StepResult initializeUpload(StepContext context) {
        PublicationStep step = context.step();
        if (step.externalRef() != null && step.state() != null) {
            return StepResult.Done.of(step.externalRef(), step.state());
        }
        SocialAccount account = accounts.findById(context.publication().accountId()).orElseThrow();
        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        InitializeUploadRequest request = new InitializeUploadRequest(
                new InitializeUploadInner(account.externalId()));
        UUID accountId = context.publication().accountId();
        var response = auth.call(accountId, authorization -> documentsApi.initializeUpload(
                authorization,
                version,
                protocol,
                "initializeUpload",
                request));
        String documentUrn = response.value().document();
        String uploadUrl = response.value().uploadUrl();
        if (documentUrn == null || uploadUrl == null) {
            return new StepResult.Fatal("LinkedIn initialize upload returned incomplete data");
        }
        return StepResult.Done.of(documentUrn, uploadUrl);
    }

    private StepResult uploadDocument(StepContext context) throws IOException {
        PublicationStep initStep = initStep(context);
        if (initStep.externalRef() == null || initStep.state() == null) {
            return new StepResult.Fatal("LinkedIn document upload missing initialize step data");
        }
        if (context.step().status() == PublicationStepStatus.DONE) {
            return StepResult.Done.of(initStep.externalRef());
        }
        PublicationItem item = soleItem(context.publication());
        MediaAsset asset = solePdfAsset(item);
        Path mediaFile = mediaStore.resolve(asset.storagePath()).orElseThrow(
                () -> new IllegalStateException("Media file missing for asset " + asset.id()));
        File uploadFile = copyToUploads(mediaFile, asset);
        String uploadUrl = resolveUploadUrl(initStep.state());
        UUID accountId = context.publication().accountId();
        auth.call(accountId, authorization -> {
            RestResponse<Void> uploaded = uploadClient.upload(uploadUrl, authorization, uploadFile);
            if (uploaded.getStatus() >= 400) {
                throw new WebApplicationException(Response.status(uploaded.getStatus()).build());
            }
            return null;
        });
        return StepResult.Done.of(initStep.externalRef());
    }

    private StepResult createPost(StepContext context) {
        PublicationStep initStep = initStep(context);
        String documentUrn = initStep.externalRef();
        if (documentUrn == null) {
            return new StepResult.Fatal("LinkedIn post missing document URN");
        }
        Publication publication = context.publication();
        PublicationItem item = soleItem(publication);
        SocialAccount account = accounts.findById(publication.accountId()).orElseThrow();
        String commentary = LinkedInCommentaryEscaper.escape(item.text());
        String title = Objects.requireNonNullElse(item.title(), "").isBlank() ? "Document" : item.title();
        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        Distribution distribution = new Distribution("MAIN_FEED", List.of(), List.of());
        MediaContent media = new MediaContent(title, documentUrn);
        CreatePostRequest request = new CreatePostRequest(
                account.externalId(),
                commentary,
                "PUBLIC",
                distribution,
                "PUBLISHED",
                false,
                new Content(media));
        UUID accountId = publication.accountId();
        RestResponse<Void> response = auth.call(accountId,
                authorization -> postsApi.createPost(authorization, version, protocol, request));
        if (response.getStatus() >= 400) {
            throw new WebApplicationException(Response.status(response.getStatus()).build());
        }
        String postUrn = response.getHeaderString("x-restli-id");
        if (postUrn == null || postUrn.isBlank()) {
            return new StepResult.Fatal("LinkedIn post created without x-restli-id header");
        }
        String permalink = "https://www.linkedin.com/feed/update/" + postUrn;
        return StepResult.Done.published(postUrn, null, postUrn, permalink);
    }

    private PublicationStep initStep(StepContext context) {
        return context.steps().stream()
                .filter(step -> LinkedInStepAction.INIT.equals(step.action()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing initialize upload step"));
    }

    private static PublicationItem soleItem(Publication publication) {
        return publication.items().stream()
                .sorted(Comparator.comparingInt(PublicationItem::position))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("LinkedIn document post requires one item"));
    }

    private MediaAsset solePdfAsset(PublicationItem item) {
        PublicationItemMedia ref = item.media().stream()
                .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("LinkedIn document post requires one PDF"));
        return mediaAssets.findById(ref.mediaAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + ref.mediaAssetId()));
    }

    private String resolveUploadUrl(String uploadUrl) {
        URI remote = URI.create(uploadUrl);
        if (!"api.linkedin.com".equalsIgnoreCase(remote.getHost())) {
            return uploadUrl;
        }
        URI base = URI.create(linkedInApiBaseUrl);
        String path = remote.getRawPath() == null ? "" : remote.getRawPath();
        if (remote.getRawQuery() != null) {
            path = path + "?" + remote.getRawQuery();
        }
        return base.resolve(path).toString();
    }

    private File copyToUploads(Path mediaFile, MediaAsset asset) throws IOException {
        Path uploadsDir = Path.of(mediaConfig.uploadsDir());
        Files.createDirectories(uploadsDir);
        Path target = uploadsDir.resolve(asset.id() + ".pdf");
        Files.copy(mediaFile, target, StandardCopyOption.REPLACE_EXISTING);
        return target.toFile();
    }
}
