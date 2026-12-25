package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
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

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.FinalizeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.InitializeRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.InitializeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.ProcessingInfo;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.StatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.CreateTweetRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.CreateTweetResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.MediaPayload;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.ReplyPayload;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.UserTweetsResponse;
import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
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
public class XPublisher implements PublisherPort {

    private static final int APPEND_CHUNK_BYTES = 8 * 1024 * 1024;
    private static final String PROCESSING_STATE = "processing";

    private final XMediaApiClient mediaApi;
    private final XPublishingApiClient publishingApi;
    private final PublishingAuth auth;
    private final XApiResponseHandler errors;
    private final MediaAssetRepository mediaAssets;
    private final MediaStore mediaStore;
    private final SocialAccountRepository accounts;
    private final MediaConfig mediaConfig;

    XPublisher(
            @RestClient XMediaApiClient mediaApi,
            @RestClient XPublishingApiClient publishingApi,
            PublishingAuth auth,
            XApiResponseHandler errors,
            MediaAssetRepository mediaAssets,
            MediaStore mediaStore,
            SocialAccountRepository accounts,
            MediaConfig mediaConfig) {
        this.mediaApi = mediaApi;
        this.publishingApi = publishingApi;
        this.auth = auth;
        this.errors = errors;
        this.mediaAssets = mediaAssets;
        this.mediaStore = mediaStore;
        this.accounts = accounts;
        this.mediaConfig = mediaConfig;
    }

    @Override
    public Network network() {
        return Network.X;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.X_THREAD);
    }

    @Override
    public List<String> plan(Publication publication) {
        List<PublicationItem> items = publication.items().stream()
                .sorted(Comparator.comparingInt(PublicationItem::position))
                .toList();
        List<String> actions = new ArrayList<>();
        for (PublicationItem item : items) {
            List<PublicationItemMedia> media = item.media().stream()
                    .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                    .toList();
            for (PublicationItemMedia attachment : media) {
                actions.add(XStepAction.uploadMedia(item.position(), attachment.position()));
            }
            actions.add(XStepAction.createPost(item.position()));
        }
        return List.copyOf(actions);
    }

    @Override
    public StepResult execute(StepContext context) {
        Optional<XStepAction> parsed = XStepAction.parse(context.step().action());
        if (parsed.isEmpty()) {
            return new StepResult.Fatal("Unknown X step action: " + context.step().action());
        }
        try {
            return switch (parsed.get().kind()) {
                case UPLOAD_MEDIA -> uploadMedia(context, parsed.get());
                case CREATE_POST -> createPost(context, parsed.get());
            };
        } catch (WebApplicationException failure) {
            return refusal(context, parsed.get(), failure);
        } catch (IOException | UncheckedIOException io) {
            String message = io.getMessage() != null ? io.getMessage() : "Media I/O failed";
            return new StepResult.Retryable(message);
        } catch (RuntimeException failure) {
            if (failure instanceof IllegalStateException state) {
                return new StepResult.Fatal(state.getMessage());
            }
            throw failure;
        }
    }

    /**
     * X does not document how it refuses a long post from an account without Premium, so any refusal of one
     * that would otherwise be final names that likely cause next to what X said.
     */
    private StepResult refusal(StepContext context, XStepAction action, WebApplicationException failure) {
        StepResult result = errors.toStepResult(failure);
        int status = failure.getResponse().getStatus();
        if (action.kind() != XStepAction.Kind.CREATE_POST || (status != 400 && status != 403)
                || !(result instanceof StepResult.Fatal fatal) || isDuplicate(fatal.reason())) {
            return result;
        }
        int length = XTextLength.length(itemAt(context.publication(), action.itemPosition()).text());
        if (length <= XTextLength.MAX_LENGTH) {
            return result;
        }
        return new StepResult.Fatal("X refused a post of " + length + " characters. More than "
                + XTextLength.MAX_LENGTH + " needs X Premium on the posting account: if it has ended, shorten the"
                + " text and reconnect the account. X said: " + fatal.reason());
    }

    private static boolean isDuplicate(String reason) {
        return reason.toLowerCase(Locale.ROOT).contains("duplicate");
    }

    private static PublicationItem itemAt(Publication publication, int position) {
        return publication.items().stream()
                .filter(candidate -> candidate.position() == position)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing item at position " + position));
    }

    private StepResult uploadMedia(StepContext context, XStepAction action) throws IOException {
        PublicationStep step = context.step();
        String processingMediaId = processingMediaId(step);
        if (processingMediaId != null) {
            return pollProcessing(context.publication().accountId(), processingMediaId, step.state());
        }
        MediaAsset asset = resolveMedia(context.publication(), action.itemPosition(), action.mediaPosition());
        Path mediaFile = mediaStore.resolve(asset.storagePath()).orElseThrow(
                () -> new IllegalStateException("Media file missing for asset " + asset.id()));
        String category = "video/mp4".equals(asset.contentType()) ? "tweet_video" : "tweet_image";
        UUID accountId = context.publication().accountId();
        UploadOutcome outcome = auth.call(accountId, authorization -> {
            try {
                InitializeResponse init = mediaApi.initialize(authorization,
                        new InitializeRequest(asset.contentType(), asset.sizeBytes(), category));
                String id = init.data().id();
                uploadSegments(authorization, id, mediaFile, asset.sizeBytes());
                FinalizeResponse finalized = mediaApi.finalizeUpload(authorization, id);
                return new UploadOutcome(id, finalized.data().processingInfo());
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        if (outcome.processingInfo() != null && needsProcessing(outcome.processingInfo().state())) {
            long seconds = outcome.processingInfo().checkAfterSecs() == null
                    ? 5L
                    : outcome.processingInfo().checkAfterSecs();
            return new StepResult.Wait(Duration.ofSeconds(seconds), processingState(outcome.mediaId()));
        }
        return StepResult.Done.of(outcome.mediaId());
    }

    private StepResult pollProcessing(UUID accountId, String mediaId, String state) {
        StepResult polled = auth.call(accountId, authorization -> {
            StatusResponse status = mediaApi.status(authorization, "STATUS", mediaId);
            ProcessingInfo info = status.data().processingInfo();
            if (info == null || "succeeded".equalsIgnoreCase(info.state())) {
                return StepResult.Done.of(mediaId);
            }
            if ("failed".equalsIgnoreCase(info.state())) {
                return new StepResult.Fatal("X media processing failed");
            }
            long seconds = info.checkAfterSecs() == null ? 5L : info.checkAfterSecs();
            return new StepResult.Wait(Duration.ofSeconds(seconds),
                    state != null ? state : processingState(mediaId));
        });
        return polled;
    }

    private StepResult createPost(StepContext context, XStepAction action) {
        Publication publication = context.publication();
        PublicationItem item = itemAt(publication, action.itemPosition());
        PublicationStep step = context.step();
        if (step.status() == PublicationStepStatus.IN_PROGRESS && step.externalRef() == null) {
            Optional<String> existing = lookupExistingTweet(publication, item, context.steps());
            if (existing.isPresent()) {
                return publishedResult(publication, existing.get(), action.itemPosition());
            }
        }
        List<String> mediaIds = mediaIdsForItem(context.steps(), action.itemPosition());
        String replyTo = replyTarget(context.steps(), action.itemPosition());
        String idempotencyKey = publication.id() + "-item-" + action.itemPosition();
        UUID accountId = publication.accountId();
        CreateTweetRequest request = buildTweetRequest(item, mediaIds, replyTo, publication.aiGenerated());
        CreateTweetResponse response = auth.call(accountId,
                authorization -> publishingApi.createTweet(authorization, idempotencyKey, request));
        String tweetId = response.data().id();
        return publishedResult(publication, tweetId, action.itemPosition());
    }

    private CreateTweetRequest buildTweetRequest(PublicationItem item, List<String> mediaIds, String replyTo,
            boolean aiGenerated) {
        MediaPayload media = mediaIds.isEmpty() ? null : new MediaPayload(mediaIds);
        ReplyPayload reply = replyTo == null ? null : new ReplyPayload(replyTo);
        Boolean madeWithAi = aiGenerated ? Boolean.TRUE : null;
        return new CreateTweetRequest(item.text(), media, reply, madeWithAi);
    }

    private StepResult publishedResult(Publication publication, String tweetId, int itemPosition) {
        boolean firstPost = publication.items().stream()
                .min(Comparator.comparingInt(PublicationItem::position))
                .map(item -> item.position() == itemPosition)
                .orElse(false);
        if (firstPost) {
            SocialAccount account = accounts.findById(publication.ownerId(), publication.accountId()).orElseThrow();
            String handle = account.handle().startsWith("@") ? account.handle().substring(1) : account.handle();
            String permalink = "https://x.com/" + handle + "/status/" + tweetId;
            return StepResult.Done.published(tweetId, null, tweetId, permalink);
        }
        return StepResult.Done.of(tweetId);
    }

    private Optional<String> lookupExistingTweet(Publication publication, PublicationItem item,
            List<PublicationStep> steps) {
        SocialAccount account = accounts.findById(publication.ownerId(), publication.accountId()).orElseThrow();
        String replyTo = replyTarget(steps, item.position());
        return auth.call(publication.accountId(), authorization -> {
            UserTweetsResponse response = publishingApi.listUserTweets(authorization, account.externalId(), 20,
                    "text,note_tweet,in_reply_to_user_id,referenced_tweets");
            if (response.data() == null) {
                return Optional.<String> empty();
            }
            for (TweetData tweet : response.data()) {
                if (!item.text().equals(tweet.fullText())) {
                    continue;
                }
                if (replyTo == null && (tweet.referencedTweets() == null || tweet.referencedTweets().isEmpty())) {
                    return Optional.of(tweet.id());
                }
                if (replyTo != null && tweet.referencedTweets() != null) {
                    boolean matchesReply = tweet.referencedTweets().stream()
                            .anyMatch(ref -> "replied_to".equals(ref.type()) && replyTo.equals(ref.id()));
                    if (matchesReply) {
                        return Optional.of(tweet.id());
                    }
                }
            }
            return Optional.empty();
        });
    }

    private String replyTarget(List<PublicationStep> steps, int itemPosition) {
        return steps.stream()
                .filter(step -> step.action().startsWith("create-post:"))
                .map(step -> XStepAction.parse(step.action()).orElse(null))
                .filter(parsed -> parsed != null && parsed.itemPosition() < itemPosition)
                .max(Comparator.comparingInt(XStepAction::itemPosition))
                .flatMap(parsed -> steps.stream()
                        .filter(step -> step.action().equals(XStepAction.createPost(parsed.itemPosition())))
                        .filter(step -> step.status() == PublicationStepStatus.DONE)
                        .map(PublicationStep::externalRef)
                        .findFirst())
                .orElse(null);
    }

    private List<String> mediaIdsForItem(List<PublicationStep> steps, int itemPosition) {
        return steps.stream()
                .filter(step -> step.action().startsWith("upload-media:"))
                .map(step -> XStepAction.parse(step.action()).orElse(null))
                .filter(parsed -> parsed != null && parsed.itemPosition() == itemPosition)
                .sorted(Comparator.comparingInt(XStepAction::mediaPosition))
                .map(parsed -> steps.stream()
                        .filter(step -> step.action().equals(
                                XStepAction.uploadMedia(parsed.itemPosition(), parsed.mediaPosition())))
                        .filter(step -> step.status() == PublicationStepStatus.DONE)
                        .map(PublicationStep::externalRef)
                        .findFirst()
                        .orElse(null))
                .filter(id -> id != null)
                .toList();
    }

    private MediaAsset resolveMedia(Publication publication, int itemPosition, int mediaPosition) {
        PublicationItem item = itemAt(publication, itemPosition);
        PublicationItemMedia ref = item.media().stream()
                .filter(media -> media.position() == mediaPosition)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing media at position " + mediaPosition));
        return mediaAssets.findById(publication.ownerId(), ref.mediaAssetId())
                .orElseThrow(() -> new IllegalStateException("Missing media asset " + ref.mediaAssetId()));
    }

    private void uploadSegments(String authorization, String mediaId, Path mediaFile, long totalBytes)
            throws IOException {
        Path uploadsDir = Path.of(mediaConfig.uploadsDir());
        Files.createDirectories(uploadsDir);
        try (FileChannel channel = FileChannel.open(mediaFile, StandardOpenOption.READ)) {
            int segmentIndex = 0;
            long offset = 0;
            while (offset < totalBytes) {
                int chunk = (int) Math.min(APPEND_CHUNK_BYTES, totalBytes - offset);
                Path segment = uploadsDir.resolve("x-segment-" + UUID.randomUUID());
                try {
                    writeSegment(channel, offset, chunk, segment);
                    mediaApi.append(authorization, mediaId, segmentIndex, segment.toFile());
                } finally {
                    Files.deleteIfExists(segment);
                }
                offset += chunk;
                segmentIndex++;
            }
        }
    }

    private static void writeSegment(FileChannel channel, long offset, int length, Path target) throws IOException {
        try (var output = Channels.newChannel(Files.newOutputStream(target))) {
            long transferred = 0;
            while (transferred < length) {
                transferred += channel.transferTo(offset + transferred, length - transferred, output);
            }
        }
    }

    private static boolean needsProcessing(String state) {
        return state != null && !"succeeded".equalsIgnoreCase(state);
    }

    private static String processingState(String mediaId) {
        return PROCESSING_STATE + ":" + mediaId;
    }

    private static String processingMediaId(PublicationStep step) {
        if (step.state() == null || !step.state().startsWith(PROCESSING_STATE + ":")) {
            return null;
        }
        return step.state().substring((PROCESSING_STATE + ":").length());
    }

    private record UploadOutcome(String mediaId, ProcessingInfo processingInfo) {
    }
}
