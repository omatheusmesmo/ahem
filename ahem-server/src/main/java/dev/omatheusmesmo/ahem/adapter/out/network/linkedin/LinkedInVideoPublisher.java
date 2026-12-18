package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Content;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.CreatePostRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.Distribution;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInPostsApiClient.MediaContent;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.FinalizeVideoUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.FinalizeVideoUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadInner;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.VideoStatusResponse;
import dev.omatheusmesmo.ahem.application.content.LinkedInCommentaryEscaper;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.network.linkedin.LinkedInNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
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
public class LinkedInVideoPublisher implements PublisherPort {

    private static final Duration POLL_INTERVAL = Duration.ofSeconds(2);

    private final LinkedInVideosApiClient videosApi;
    private final LinkedInPostsApiClient postsApi;
    private final LinkedInBinaryUploadClient uploadClient;
    private final LinkedInPublishingAuth auth;
    private final LinkedInApiResponseHandler errors;
    private final LinkedInNetworkConfig linkedInConfig;
    private final LinkedInVideoSessionCodec sessionCodec;
    private final MediaAssetRepository mediaAssets;
    private final MediaStore mediaStore;
    private final SocialAccountRepository accounts;
    private final PublicationStepRepository steps;
    private final MediaConfig mediaConfig;
    private final String linkedInApiBaseUrl;
    private final Clock clock;

    LinkedInVideoPublisher(
            @RestClient LinkedInVideosApiClient videosApi,
            @RestClient LinkedInPostsApiClient postsApi,
            @RestClient LinkedInBinaryUploadClient uploadClient,
            LinkedInPublishingAuth auth,
            LinkedInApiResponseHandler errors,
            LinkedInNetworkConfig linkedInConfig,
            LinkedInVideoSessionCodec sessionCodec,
            MediaAssetRepository mediaAssets,
            MediaStore mediaStore,
            SocialAccountRepository accounts,
            PublicationStepRepository steps,
            MediaConfig mediaConfig,
            @ConfigProperty(name = "quarkus.rest-client.linkedin-api.url") String linkedInApiBaseUrl,
            Clock clock) {
        this.videosApi = videosApi;
        this.postsApi = postsApi;
        this.uploadClient = uploadClient;
        this.auth = auth;
        this.errors = errors;
        this.linkedInConfig = linkedInConfig;
        this.sessionCodec = sessionCodec;
        this.mediaAssets = mediaAssets;
        this.mediaStore = mediaStore;
        this.accounts = accounts;
        this.steps = steps;
        this.mediaConfig = mediaConfig;
        this.linkedInApiBaseUrl = linkedInApiBaseUrl;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.LINKEDIN;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.LINKEDIN_VIDEO);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of(LinkedInVideoStepAction.INIT);
    }

    @Override
    public StepResult execute(StepContext context) {
        String action = context.step().action();
        try {
            if (LinkedInVideoStepAction.INIT.equals(action)) {
                return initializeVideo(context);
            }
            if (LinkedInVideoStepAction.isUploadPart(action)) {
                return uploadPart(context, action);
            }
            if (LinkedInVideoStepAction.FINALIZE.equals(action)) {
                return finalizeUpload(context);
            }
            if (LinkedInVideoStepAction.POLL.equals(action)) {
                return pollProcessing(context);
            }
            if (LinkedInVideoStepAction.CREATE_POST.equals(action)) {
                return createPost(context);
            }
            return new StepResult.Fatal("Unknown LinkedIn video step action: " + action);
        } catch (WebApplicationException failure) {
            return errors.toStepResult(failure);
        } catch (IOException | UncheckedIOException io) {
            String message = io.getMessage() != null ? io.getMessage() : "Video I/O failed";
            return new StepResult.Retryable(message);
        } catch (RuntimeException failure) {
            if (failure instanceof IllegalStateException state) {
                return new StepResult.Fatal(state.getMessage());
            }
            throw failure;
        }
    }

    private StepResult initializeVideo(StepContext context) throws IOException {
        PublicationStep step = context.step();
        if (step.externalRef() != null && step.state() != null && step.status() == PublicationStepStatus.DONE) {
            return StepResult.Done.of(step.externalRef(), step.state());
        }
        PublicationItem item = soleItem(context.publication());
        MediaAsset asset = soleVideoAsset(item);
        Path mediaFile = mediaStore.resolve(asset.storagePath()).orElseThrow(
                () -> new IllegalStateException("Media file missing for asset " + asset.id()));
        SocialAccount account = accounts.findById(context.publication().accountId()).orElseThrow();
        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        InitializeVideoUploadRequest request = new InitializeVideoUploadRequest(
                new InitializeVideoUploadInner(account.externalId(), asset.sizeBytes(), false, false));
        UUID accountId = context.publication().accountId();
        var response = auth.call(accountId, authorization -> videosApi.initializeUpload(
                authorization,
                version,
                protocol,
                "initializeUpload",
                request));
        LinkedInVideoSession session = LinkedInVideoSessionCodec.fromInitializeResponse(response.value(), asset.id());
        List<String> appended = new ArrayList<>();
        for (int i = 0; i < session.instructions().size(); i++) {
            appended.add(LinkedInVideoStepAction.uploadPart(i));
        }
        appended.add(LinkedInVideoStepAction.FINALIZE);
        appended.add(LinkedInVideoStepAction.POLL);
        appended.add(LinkedInVideoStepAction.CREATE_POST);
        String state = sessionCodec.write(session);
        return StepResult.Done.appendSteps(session.videoUrn(), state, List.copyOf(appended));
    }

    private StepResult uploadPart(StepContext context, String action) throws IOException {
        OptionalInt partIndex = LinkedInVideoStepAction.uploadPartIndex(action);
        if (partIndex.isEmpty()) {
            return new StepResult.Fatal("Invalid upload part action: " + action);
        }
        PublicationStep step = context.step();
        if (step.status() == PublicationStepStatus.DONE && step.externalRef() != null) {
            return StepResult.Done.of(step.externalRef());
        }
        LinkedInVideoSession session = sessionCodec.read(latestInitStep(context).state());
        if (partIndex.getAsInt() >= session.instructions().size()) {
            return new StepResult.Fatal("Upload part index out of range: " + partIndex.getAsInt());
        }
        LinkedInVideoSession.UploadInstruction instruction = session.instructions().get(partIndex.getAsInt());
        MediaAsset asset = mediaAssets.findById(session.mediaAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + session.mediaAssetId()));
        Path mediaFile = mediaStore.resolve(asset.storagePath()).orElseThrow(
                () -> new IllegalStateException("Media file missing for asset " + asset.id()));
        Path partFile = materializePart(mediaFile, asset.id(), partIndex.getAsInt(), instruction.firstByte(),
                instruction.lastByte());
        long length = instruction.lastByte() - instruction.firstByte() + 1;
        String contentRange = "bytes " + instruction.firstByte() + "-" + instruction.lastByte() + "/" + asset.sizeBytes();
        String uploadUrl = resolveUploadUrl(instruction.uploadUrl());
        try {
            RestResponse<Void> uploaded = uploadClient.uploadVideoPart(uploadUrl, length, contentRange,
                    partFile.toFile());
            if (uploaded.getStatus() == 401) {
                return restartAfterExpiredUrls(context);
            }
            if (uploaded.getStatus() >= 400) {
                throw new WebApplicationException(Response.status(uploaded.getStatus()).build());
            }
            String etag = normalizeEtag(uploaded.getHeaderString("ETag"));
            if (etag == null || etag.isBlank()) {
                return new StepResult.Fatal("LinkedIn video part upload returned no ETag");
            }
            return StepResult.Done.of(etag);
        } catch (WebApplicationException failure) {
            if (failure.getResponse().getStatus() == 401) {
                return restartAfterExpiredUrls(context);
            }
            throw failure;
        }
    }

    private StepResult restartAfterExpiredUrls(StepContext context) {
        long initSteps = context.steps().stream()
                .filter(step -> LinkedInVideoStepAction.INIT.equals(step.action()))
                .count();
        if (initSteps >= 2) {
            return new StepResult.Fatal("LinkedIn video upload URLs expired after one re-initialize");
        }
        Instant now = clock.instant();
        discardPendingVideoSteps(context, now);
        return StepResult.Done.appendSteps("discarded", null, List.of(LinkedInVideoStepAction.INIT));
    }

    private void discardPendingVideoSteps(StepContext context, Instant now) {
        for (PublicationStep step : context.steps()) {
            if (LinkedInVideoStepAction.isUploadPart(step.action())) {
                if (!"discarded".equals(step.externalRef())) {
                    steps.save(step.markDone("discarded", null, now));
                }
                continue;
            }
            if (step.status() == PublicationStepStatus.DONE) {
                continue;
            }
            if (LinkedInVideoStepAction.FINALIZE.equals(step.action())
                    || LinkedInVideoStepAction.POLL.equals(step.action())
                    || LinkedInVideoStepAction.CREATE_POST.equals(step.action())) {
                steps.save(step.markDone("discarded", null, now));
            }
        }
    }

    private StepResult finalizeUpload(StepContext context) {
        LinkedInVideoSession session = sessionCodec.read(latestInitStep(context).state());
        List<String> partIds = context.steps().stream()
                .filter(step -> LinkedInVideoStepAction.isUploadPart(step.action()))
                .filter(step -> step.status() == PublicationStepStatus.DONE)
                .filter(step -> step.externalRef() != null && !isDiscardedPart(step.externalRef()))
                .sorted(Comparator.comparingInt(step -> LinkedInVideoStepAction.uploadPartIndex(step.action()).orElse(0)))
                .map(PublicationStep::externalRef)
                .toList();
        if (partIds.size() != session.instructions().size()) {
            return new StepResult.Fatal("LinkedIn video finalize missing uploaded part ETags");
        }
        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        FinalizeVideoUploadRequest request = new FinalizeVideoUploadRequest(
                new FinalizeVideoUploadInner(session.videoUrn(), session.uploadToken(), partIds));
        UUID accountId = context.publication().accountId();
        auth.call(accountId, authorization -> {
            videosApi.finalizeUpload(authorization, version, protocol, "finalizeUpload", request);
            return null;
        });
        return StepResult.Done.of(session.videoUrn());
    }

    private StepResult pollProcessing(StepContext context) {
        LinkedInVideoSession session = sessionCodec.read(latestInitStep(context).state());
        String encodedUrn = URLEncoder.encode(session.videoUrn(), StandardCharsets.UTF_8);
        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        UUID accountId = context.publication().accountId();
        VideoStatusResponse status = auth.call(accountId, authorization -> videosApi.getVideo(
                authorization, version, protocol, encodedUrn));
        if (status == null || status.status() == null) {
            return new StepResult.Retryable("LinkedIn video status unavailable");
        }
        return switch (status.status()) {
            case "AVAILABLE" -> StepResult.Done.of(session.videoUrn());
            case "PROCESSING_FAILED" -> new StepResult.Fatal(
                    status.processingFailureReason() != null ? status.processingFailureReason()
                            : "LinkedIn video processing failed");
            case "PROCESSING", "WAITING_UPLOAD" -> new StepResult.Wait(POLL_INTERVAL, session.videoUrn());
            default -> new StepResult.Wait(POLL_INTERVAL, session.videoUrn());
        };
    }

    private StepResult createPost(StepContext context) {
        LinkedInVideoSession session = sessionCodec.read(latestInitStep(context).state());
        Publication publication = context.publication();
        PublicationItem item = soleItem(publication);
        SocialAccount account = accounts.findById(publication.accountId()).orElseThrow();
        String commentary = LinkedInCommentaryEscaper.escape(item.text());
        String title = Objects.requireNonNullElse(item.title(), "").isBlank() ? null : item.title();
        String version = linkedInConfig.apiVersion();
        String protocol = LinkedInApiResponseHandler.restliProtocolVersion();
        Distribution distribution = new Distribution("MAIN_FEED", List.of(), List.of());
        MediaContent media = new MediaContent(title != null ? title : "", session.videoUrn());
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

    private PublicationStep latestInitStep(StepContext context) {
        return context.steps().stream()
                .filter(step -> LinkedInVideoStepAction.INIT.equals(step.action()))
                .filter(step -> step.state() != null)
                .max(Comparator.comparingInt(PublicationStep::position))
                .orElseThrow(() -> new IllegalStateException("Missing initialize video step"));
    }

    private Path materializePart(Path source, UUID assetId, int partIndex, long firstByte, long lastByte)
            throws IOException {
        Path uploadsDir = Path.of(mediaConfig.uploadsDir());
        Files.createDirectories(uploadsDir);
        Path part = uploadsDir.resolve(assetId + "-part-" + partIndex + ".mp4");
        long length = lastByte - firstByte + 1;
        try (FileChannel in = FileChannel.open(source, StandardOpenOption.READ);
                FileChannel out = FileChannel.open(part, StandardOpenOption.WRITE, StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING)) {
            in.transferTo(firstByte, length, out);
        }
        return part;
    }

    private static boolean isDiscardedPart(String externalRef) {
        return "discarded".equals(externalRef) || "expired".equals(externalRef);
    }

    private static String normalizeEtag(String etag) {
        if (etag == null) {
            return null;
        }
        String trimmed = etag.trim();
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length() > 1) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        if (trimmed.endsWith("--gzip")) {
            trimmed = trimmed.substring(0, trimmed.length() - "--gzip".length());
        }
        return trimmed;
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

    private static PublicationItem soleItem(Publication publication) {
        return publication.items().stream()
                .sorted(Comparator.comparingInt(PublicationItem::position))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("LinkedIn video post requires one item"));
    }

    private MediaAsset soleVideoAsset(PublicationItem item) {
        PublicationItemMedia ref = item.media().stream()
                .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("LinkedIn video post requires one video"));
        return mediaAssets.findById(ref.mediaAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + ref.mediaAssetId()));
    }
}
