package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.InsertVideoRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.PaidProductPlacementDetails;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoItem;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoSnippet;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoStatus;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideosListResponse;
import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.content.PublicationValidator;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeNetworkConfig;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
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

@ApplicationScoped
@Priority(0)
public class YouTubePublisher implements PublisherPort {

    private static final long CHUNK_ALIGNMENT_BYTES = 262_144L;
    private static final String INSERT_PARTS = "snippet,status,paidProductPlacementDetails";
    private static final String VERIFY_PARTS = "status,processingDetails";
    private static final String UPLOAD_IN_PROGRESS_STATE = "UPLOADING";
    private static final String MADE_FOR_KIDS_TASK_KIND = "YOUTUBE_MADE_FOR_KIDS";

    private final YouTubeApiClient youtubeApi;
    private final YouTubeResumableUploadClient uploadClient;
    private final PublishingAuth auth;
    private final YouTubeApiResponseHandler errors;
    private final YouTubeUploadSessionCodec sessionCodec;
    private final YouTubeNetworkConfig youtubeConfig;
    private final YouTubeQuotaRepository quota;
    private final MediaAssetRepository mediaAssets;
    private final MediaStore mediaStore;
    private final MediaConfig mediaConfig;
    private final String youtubeApiBaseUrl;
    private final Clock clock;

    YouTubePublisher(
            @RestClient YouTubeApiClient youtubeApi,
            @RestClient YouTubeResumableUploadClient uploadClient,
            PublishingAuth auth,
            YouTubeApiResponseHandler errors,
            YouTubeUploadSessionCodec sessionCodec,
            YouTubeNetworkConfig youtubeConfig,
            YouTubeQuotaRepository quota,
            MediaAssetRepository mediaAssets,
            MediaStore mediaStore,
            MediaConfig mediaConfig,
            @ConfigProperty(name = "quarkus.rest-client.youtube-api.url") String youtubeApiBaseUrl,
            Clock clock) {
        this.youtubeApi = youtubeApi;
        this.uploadClient = uploadClient;
        this.auth = auth;
        this.errors = errors;
        this.sessionCodec = sessionCodec;
        this.youtubeConfig = youtubeConfig;
        this.quota = quota;
        this.mediaAssets = mediaAssets;
        this.mediaStore = mediaStore;
        this.mediaConfig = mediaConfig;
        this.youtubeApiBaseUrl = youtubeApiBaseUrl;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.YOUTUBE;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.YOUTUBE_SHORT, PublicationFormat.YOUTUBE_VIDEO);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of(YouTubeStepAction.START_SESSION);
    }

    @Override
    public StepResult execute(StepContext context) {
        String action = context.step().action();
        try {
            return switch (action) {
                case YouTubeStepAction.START_SESSION -> startSession(context);
                case YouTubeStepAction.UPLOAD_BYTES -> uploadBytes(context);
                case YouTubeStepAction.VERIFY_VIDEO -> verifyVideo(context);
                case YouTubeStepAction.UPLOAD_THUMBNAIL -> uploadThumbnail(context);
                default -> new StepResult.Fatal("Unknown YouTube step action: " + action);
            };
        } catch (WebApplicationException failure) {
            return errors.toStepResult(failure);
        } catch (IOException | UncheckedIOException io) {
            String message = io.getMessage() != null ? io.getMessage() : "YouTube upload I/O failed";
            return new StepResult.Retryable(message);
        } catch (IllegalStateException state) {
            return new StepResult.Fatal(state.getMessage());
        }
    }

    private StepResult startSession(StepContext context) {
        Publication publication = context.publication();
        PublicationItem item = soleItem(publication);
        String validationError = validateMetadata(item);
        if (validationError != null) {
            return new StepResult.Fatal(validationError);
        }
        MediaAsset video = requirePrimaryVideo(publication.ownerId(), item);
        Optional<MediaAsset> thumbnail = findThumbnail(publication.ownerId(), item);
        if (thumbnail.isPresent() && thumbnail.get().sizeBytes() > PublicationValidator.YOUTUBE_MAX_THUMBNAIL_BYTES) {
            return new StepResult.Fatal("YouTube thumbnail exceeds 50 MiB limit");
        }
        mediaStore.resolve(video.storagePath())
                .orElseThrow(() -> new IllegalStateException("Media file missing for asset " + video.id()));

        Instant now = clock.instant();
        LocalDate today = YouTubeQuotaClock.quotaDate(now);
        int uploadsToday = quota.usageForAcrossOwners(publication.accountId(), today, YouTubeQuotaBucket.UPLOADS);
        if (uploadsToday >= youtubeConfig.dailyCap()) {
            return new StepResult.NeedsAttention(
                    "YouTube local daily upload cap (" + youtubeConfig.dailyCap() + ") reached for channel");
        }

        boolean uploadAhead = youtubeConfig.uploadAhead() && publication.scheduledAt() != null;
        String requestedPrivacy = uploadAhead ? "private" : "public";
        String publishAt = uploadAhead ? publication.scheduledAt().toString() : null;
        Boolean containsSynthetic = publication.aiGenerated() ? Boolean.TRUE : null;
        String defaultLanguage = youtubeConfig.defaultLanguage()
                .filter(lang -> !lang.isBlank())
                .orElse(null);

        InsertVideoRequest body = new InsertVideoRequest(
                new VideoSnippet(item.title(), item.text(), youtubeConfig.categoryId(), null, defaultLanguage),
                new VideoStatus(requestedPrivacy, publishAt, publication.madeForKids(), containsSynthetic),
                new PaidProductPlacementDetails(false));

        RestResponse<Void> response = auth.call(publication.accountId(), authorization -> youtubeApi
                .initializeResumableUpload(
                        authorization,
                        "resumable",
                        INSERT_PARTS,
                        video.sizeBytes(),
                        video.contentType(),
                        body));
        if (response.getStatus() >= 400) {
            return errors.toStepResult(response.getStatus(), null, response.getHeaderString("Retry-After"));
        }
        recordQuota(publication.accountId(), YouTubeQuotaBucket.UPLOADS,
                youtubeConfig.quota().videosInsertCost(), now);
        String location = response.getHeaderString("Location");
        if (location == null || location.isBlank()) {
            return new StepResult.Fatal("YouTube resumable upload did not return a Location session URI");
        }

        YouTubeUploadSession session = new YouTubeUploadSession(
                location,
                video.id(),
                thumbnail.map(MediaAsset::id).orElse(null),
                video.sizeBytes(),
                video.contentType(),
                requestedPrivacy);
        List<String> appended = new ArrayList<>();
        appended.add(YouTubeStepAction.UPLOAD_BYTES);
        appended.add(YouTubeStepAction.VERIFY_VIDEO);
        if (thumbnail.isPresent()) {
            appended.add(YouTubeStepAction.UPLOAD_THUMBNAIL);
        }
        return StepResult.Done.appendSteps(location, sessionCodec.write(session), appended);
    }

    private StepResult uploadBytes(StepContext context) throws IOException {
        YouTubeUploadSession session = loadSession(context);
        MediaAsset video = mediaAssets.findById(context.publication().ownerId(), session.mediaAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + session.mediaAssetId()));
        Path mediaFile = mediaStore.resolve(video.storagePath())
                .orElseThrow(() -> new IllegalStateException("Media file missing for asset " + video.id()));
        String sessionUri = resolveSessionUri(session.sessionUri());
        long total = session.totalBytes();

        long offset = 0L;
        if (context.step().attempts() > 0 || UPLOAD_IN_PROGRESS_STATE.equals(context.step().state())) {
            RangeProbe probe = queryCommittedRange(sessionUri, total);
            if (probe.terminalResult() != null) {
                return probe.terminalResult();
            }
            if (probe.videoId() != null) {
                String permalink = permalink(context.publication().format(), probe.videoId());
                return StepResult.Done.published(probe.videoId(), "UPLOADED", probe.videoId(), permalink);
            }
            offset = probe.committedOffset();
        }

        long chunkSize = effectiveChunkSize();
        while (offset < total) {
            long length = Math.min(chunkSize, total - offset);
            long end = offset + length - 1;
            String contentRange = "bytes " + offset + "-" + end + "/" + total;
            RestResponse<String> response = sendChunk(sessionUri, session.contentType(), mediaFile, video.id(), offset,
                    length, total, contentRange);
            int status = response.getStatus();
            if (status == 200 || status == 201) {
                String videoId = errors.extractVideoId(response.getEntity());
                if (videoId == null) {
                    return new StepResult.Fatal("YouTube upload completed without returning a video id");
                }
                String permalink = permalink(context.publication().format(), videoId);
                return StepResult.Done.published(videoId, "UPLOADED", videoId, permalink);
            }
            if (status == 308) {
                Optional<Long> committed = parseRangeEnd(response.getHeaderString("Range"));
                offset = committed.map(last -> last + 1).orElse(end + 1);
                continue;
            }
            if (status == 404 || status == 410) {
                return new StepResult.Fatal(
                        "YouTube resumable upload session expired; retry to start a new session");
            }
            return errors.toStepResult(status, response.getEntity(), response.getHeaderString("Retry-After"));
        }
        return new StepResult.Retryable("YouTube upload reached end of file without completion response");
    }

    private StepResult verifyVideo(StepContext context) {
        YouTubeUploadSession session = loadSession(context);
        Publication publication = context.publication();
        String videoId = resolveVideoId(context);
        if (videoId == null || videoId.isBlank()) {
            return new StepResult.Fatal("YouTube video id is missing for verification");
        }
        VideosListResponse response = auth.call(publication.accountId(),
                authorization -> youtubeApi.videos(authorization, VERIFY_PARTS, videoId));
        recordQuota(publication.accountId(), YouTubeQuotaBucket.GENERAL,
                youtubeConfig.quota().videosListCost(), clock.instant());

        if (response == null || response.items() == null || response.items().isEmpty()) {
            return new StepResult.Retryable("YouTube video status is not available yet");
        }
        VideoItem item = response.items().getFirst();
        if (item == null || item.status() == null) {
            return new StepResult.Retryable("YouTube video status details are missing");
        }

        String uploadStatus = lower(item.status().uploadStatus());
        if ("rejected".equals(uploadStatus) || "failed".equals(uploadStatus)) {
            String reason = item.status().rejectionReason() != null
                    ? item.status().rejectionReason()
                    : item.status().failureReason();
            String detail = reason != null && !reason.isBlank() ? reason : uploadStatus;
            return new StepResult.Fatal("YouTube upload " + uploadStatus + ": " + detail);
        }

        String processingStatus = item.processingDetails() == null
                ? null
                : lower(item.processingDetails().processingStatus());
        if ("failed".equals(processingStatus) || "terminated".equals(processingStatus)) {
            String reason = item.processingDetails().processingFailureReason();
            String detail = reason != null && !reason.isBlank() ? reason : processingStatus;
            return new StepResult.Fatal("YouTube video processing " + processingStatus + ": " + detail);
        }

        if (session.thumbnailAssetId() != null && "processing".equals(processingStatus)) {
            return new StepResult.Wait(youtubeConfig.processingPollInterval(), "PROCESSING");
        }

        String actualPrivacy = lower(item.status().privacyStatus());
        String requestedPrivacy = lower(session.requestedPrivacy());
        if (!actualPrivacy.isEmpty() && !actualPrivacy.equals(requestedPrivacy)) {
            return new StepResult.NeedsAttention(
                    "YouTube stored the video with privacy status '" + actualPrivacy
                            + "' instead of requested '" + requestedPrivacy
                            + "'. Channel or account settings can force uploads to private. "
                            + "Review the video in YouTube Studio.");
        }

        String permalink = permalink(publication.format(), videoId);
        if (publication.madeForKids() == null) {
            context.manualTasks().open(context.publication().ownerId(),
                    publication.id(),
                    MADE_FOR_KIDS_TASK_KIND,
                    "Set Made for Kids designation on YouTube",
                    "This video was uploaded without an explicit selfDeclaredMadeForKids value. "
                            + "Open YouTube Studio and set the Made for Kids audience designation.",
                    permalink);
        }
        return StepResult.Done.published(videoId, "VERIFIED", videoId, permalink);
    }

    private StepResult uploadThumbnail(StepContext context) {
        YouTubeUploadSession session = loadSession(context);
        if (session.thumbnailAssetId() == null) {
            return StepResult.Done.of("no-thumbnail");
        }
        String videoId = resolveVideoId(context);
        if (videoId == null || videoId.isBlank()) {
            return new StepResult.Fatal("YouTube video id is missing for thumbnail upload");
        }
        MediaAsset thumbnail = mediaAssets.findById(context.publication().ownerId(), session.thumbnailAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing thumbnail asset "
                        + session.thumbnailAssetId()));
        Path thumbnailFile = mediaStore.resolve(thumbnail.storagePath())
                .orElseThrow(() -> new IllegalStateException("Thumbnail file missing for asset " + thumbnail.id()));
        File body = thumbnailFile.toFile();
        RestResponse<String> response = auth.call(context.publication().accountId(),
                authorization -> youtubeApi.setThumbnail(
                        authorization,
                        videoId,
                        thumbnail.contentType(),
                        thumbnail.sizeBytes(),
                        body));
        recordQuota(context.publication().accountId(), YouTubeQuotaBucket.GENERAL,
                youtubeConfig.quota().thumbnailsSetCost(), clock.instant());
        if (response.getStatus() >= 400) {
            return errors.toStepResult(response.getStatus(), response.getEntity(),
                    response.getHeaderString("Retry-After"));
        }
        return StepResult.Done.of(videoId, "THUMBNAIL_SET");
    }

    private RangeProbe queryCommittedRange(String sessionUri, long total) {
        String probeRange = "bytes */" + total;
        try {
            RestResponse<String> response = uploadClient.queryStatus(sessionUri, 0L, probeRange);
            return interpretProbeResponse(response.getStatus(), response.getHeaderString("Range"),
                    response.getEntity(), response.getHeaderString("Retry-After"));
        } catch (WebApplicationException failure) {
            return interpretProbeResponse(
                    failure.getResponse().getStatus(),
                    failure.getResponse().getHeaderString("Range"),
                    YouTubeApiResponseHandler.readBody(failure.getResponse()),
                    failure.getResponse().getHeaderString("Retry-After"));
        }
    }

    private RangeProbe interpretProbeResponse(int status, String rangeHeader, String body, String retryAfter) {
        if (status == 200 || status == 201) {
            String videoId = errors.extractVideoId(body);
            if (videoId == null) {
                return new RangeProbe(0L, null,
                        new StepResult.Fatal("YouTube session query completed without returning a video id"));
            }
            return new RangeProbe(0L, videoId, null);
        }
        if (status == 308) {
            long committed = parseRangeEnd(rangeHeader).map(last -> last + 1).orElse(0L);
            return new RangeProbe(committed, null, null);
        }
        if (status == 404 || status == 410) {
            return new RangeProbe(0L, null, new StepResult.Fatal(
                    "YouTube resumable upload session expired; retry to start a new session"));
        }
        return new RangeProbe(0L, null, errors.toStepResult(status, body, retryAfter));
    }

    private RestResponse<String> sendChunk(
            String sessionUri,
            String contentType,
            Path mediaFile,
            UUID assetId,
            long offset,
            long length,
            long total,
            String contentRange) throws IOException {
        Path tempChunk = null;
        File bodyFile;
        if (offset == 0L && length == total) {
            bodyFile = mediaFile.toFile();
        } else {
            tempChunk = materializeChunk(mediaFile, assetId, offset, length);
            bodyFile = tempChunk.toFile();
        }
        try {
            return uploadClient.uploadChunk(sessionUri, contentType, length, contentRange, bodyFile);
        } catch (WebApplicationException failure) {
            int status = failure.getResponse().getStatus();
            if (status == 308) {
                return RestResponse.ResponseBuilder.<String> create(status)
                        .header("Range", failure.getResponse().getHeaderString("Range"))
                        .build();
            }
            throw failure;
        } finally {
            if (tempChunk != null) {
                Files.deleteIfExists(tempChunk);
            }
        }
    }

    private Path materializeChunk(Path source, UUID assetId, long offset, long length) throws IOException {
        Path uploadsDir = Path.of(mediaConfig.uploadsDir());
        Files.createDirectories(uploadsDir);
        Path chunk = uploadsDir.resolve("yt-" + assetId + "-" + offset + "-" + UUID.randomUUID() + ".part");
        try (FileChannel in = FileChannel.open(source, StandardOpenOption.READ);
                FileChannel out = FileChannel.open(chunk, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW)) {
            long transferred = 0L;
            while (transferred < length) {
                long moved = in.transferTo(offset + transferred, length - transferred, out);
                if (moved <= 0L) {
                    throw new IOException("Could not read media chunk at offset " + (offset + transferred));
                }
                transferred += moved;
            }
        }
        return chunk;
    }

    private YouTubeUploadSession loadSession(StepContext context) {
        PublicationStep start = context.steps().stream()
                .filter(step -> YouTubeStepAction.START_SESSION.equals(step.action()))
                .filter(step -> step.state() != null && !step.state().isBlank())
                .max(Comparator.comparingInt(PublicationStep::position))
                .orElseThrow(() -> new IllegalStateException("Missing YouTube start-session step state"));
        return sessionCodec.read(start.state());
    }

    private String resolveVideoId(StepContext context) {
        if (context.publication().externalId() != null && !context.publication().externalId().isBlank()) {
            return context.publication().externalId();
        }
        return context.steps().stream()
                .filter(step -> YouTubeStepAction.UPLOAD_BYTES.equals(step.action()))
                .map(PublicationStep::externalRef)
                .filter(ref -> ref != null && !ref.isBlank())
                .findFirst()
                .orElse(null);
    }

    private String resolveSessionUri(String sessionUri) {
        URI remote = URI.create(sessionUri);
        String host = remote.getHost();
        if (!"youtube.googleapis.com".equalsIgnoreCase(host)
                && !"www.googleapis.com".equalsIgnoreCase(host)) {
            return sessionUri;
        }
        URI base = URI.create(youtubeApiBaseUrl);
        String path = remote.getRawPath() == null ? "" : remote.getRawPath();
        if (remote.getRawQuery() != null) {
            path = path + "?" + remote.getRawQuery();
        }
        return base.resolve(path).toString();
    }

    private void recordQuota(UUID accountId, YouTubeQuotaBucket bucket, int units, Instant now) {
        quota.recordUsage(accountId, YouTubeQuotaClock.quotaDate(now), bucket, units, now);
    }

    private long effectiveChunkSize() {
        long configured = youtubeConfig.chunkSizeBytes();
        if (configured < CHUNK_ALIGNMENT_BYTES) {
            return CHUNK_ALIGNMENT_BYTES;
        }
        return (configured / CHUNK_ALIGNMENT_BYTES) * CHUNK_ALIGNMENT_BYTES;
    }

    private static Optional<Long> parseRangeEnd(String header) {
        if (header == null || header.isBlank()) {
            return Optional.empty();
        }
        String trimmed = header.trim().toLowerCase(Locale.ROOT);
        if (!trimmed.startsWith("bytes=")) {
            return Optional.empty();
        }
        String range = trimmed.substring("bytes=".length());
        int dash = range.indexOf('-');
        if (dash < 0 || dash + 1 >= range.length()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(range.substring(dash + 1).trim()));
        } catch (NumberFormatException invalid) {
            return Optional.empty();
        }
    }

    private static String validateMetadata(PublicationItem item) {
        if (item.title() == null || item.title().isBlank()) {
            return "YouTube upload requires a non-blank title";
        }
        int titleLength = item.title().codePointCount(0, item.title().length());
        FormatLimits limits = FormatLimits.of(PublicationFormat.YOUTUBE_VIDEO);
        if (titleLength > limits.maxTitle()) {
            return "YouTube title exceeds " + limits.maxTitle() + " characters (got " + titleLength + ")";
        }
        if (item.title().indexOf('<') >= 0 || item.title().indexOf('>') >= 0) {
            return "YouTube title cannot contain '<' or '>'";
        }
        if (item.text().indexOf('<') >= 0 || item.text().indexOf('>') >= 0) {
            return "YouTube description cannot contain '<' or '>'";
        }
        int descriptionLength = item.text().codePointCount(0, item.text().length());
        if (descriptionLength > limits.maxText()) {
            return "YouTube description exceeds " + limits.maxText() + " characters (got " + descriptionLength
                    + ")";
        }
        return null;
    }

    private static PublicationItem soleItem(Publication publication) {
        return publication.items().stream()
                .sorted(Comparator.comparingInt(PublicationItem::position))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("YouTube publication requires one item"));
    }

    private MediaAsset requirePrimaryVideo(UUID ownerId, PublicationItem item) {
        PublicationItemMedia ref = item.media().stream()
                .filter(media -> media.role() == MediaRole.PRIMARY)
                .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("YouTube publication requires one primary video"));
        return mediaAssets.findById(ownerId, ref.mediaAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + ref.mediaAssetId()));
    }

    private Optional<MediaAsset> findThumbnail(UUID ownerId, PublicationItem item) {
        return item.media().stream()
                .filter(media -> media.role() == MediaRole.THUMBNAIL)
                .findFirst()
                .flatMap(ref -> mediaAssets.findById(ownerId, ref.mediaAssetId()));
    }

    private static String permalink(PublicationFormat format, String videoId) {
        return format == PublicationFormat.YOUTUBE_SHORT
                ? "https://www.youtube.com/shorts/" + videoId
                : "https://www.youtube.com/watch?v=" + videoId;
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private record RangeProbe(long committedOffset, String videoId, StepResult terminalResult) {
    }
}
