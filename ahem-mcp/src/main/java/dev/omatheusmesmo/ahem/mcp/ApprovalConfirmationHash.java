package dev.omatheusmesmo.ahem.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;

final class ApprovalConfirmationHash {

    static final String YOUTUBE_UPLOAD_NOTICE = "By clicking 'upload,' you certify that the content you are uploading complies with the YouTube Terms of Service (including the YouTube Community Guidelines) at https://www.youtube.com/t/terms. Please be sure not to violate others' copyright or privacy rights.";

    static final String YOUTUBE_MADE_FOR_KIDS_NOTE = "madeForKids is unset on this publication. Confirm or designate Made for Kids explicitly before upload or in YouTube Studio per YouTube API ToS Sec 9.1.";

    private static final HexFormat HEX = HexFormat.of();

    private ApprovalConfirmationHash() {
    }

    static String compute(PublicationResponse publication) {
        MessageDigest digest = sha256();
        feed(digest, "id", publication.id().toString());
        feed(digest, "version", Long.toString(publication.version()));
        feed(digest, "accountId", publication.accountId().toString());
        feed(digest, "network", safe(publication.network()));
        feed(digest, "format", safe(publication.format()));
        feed(digest, "status", safe(publication.status()));
        feed(digest, "scheduledAt", publication.scheduledAt() == null ? "" : publication.scheduledAt().toString());
        feed(digest, "aiGenerated", Boolean.toString(publication.aiGenerated()));
        feed(digest, "madeForKids", publication.madeForKids() == null ? "" : Boolean.toString(publication.madeForKids()));

        List<PublicationItemResponse> items = (publication.items() == null ? List.<PublicationItemResponse> of()
                : publication.items()).stream()
                .sorted(Comparator.comparingInt(PublicationItemResponse::position))
                .toList();
        feed(digest, "itemCount", Integer.toString(items.size()));
        for (PublicationItemResponse item : items) {
            feed(digest, "item.position", Integer.toString(item.position()));
            feed(digest, "item.title", safe(item.title()));
            feed(digest, "item.text", safe(item.text()));
            feed(digest, "item.altText", safe(item.altText()));
            List<PublicationMediaResponse> media = (item.media() == null ? List.<PublicationMediaResponse> of()
                    : item.media()).stream()
                    .sorted(Comparator.comparingInt(PublicationMediaResponse::position))
                    .toList();
            feed(digest, "mediaCount", Integer.toString(media.size()));
            for (PublicationMediaResponse ref : media) {
                feed(digest, "media.position", Integer.toString(ref.position()));
                feed(digest, "media.assetId", ref.mediaAssetId().toString());
                feed(digest, "media.role", safe(ref.role()));
                feed(digest, "media.altText", safe(ref.altText()));
            }
        }
        return HEX.formatHex(digest.digest());
    }

    static boolean matches(String expected, String supplied) {
        if (expected == null || supplied == null || supplied.isBlank()) {
            return false;
        }
        byte[] left = expected.getBytes(StandardCharsets.UTF_8);
        byte[] right = supplied.trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(left, right);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static void feed(MessageDigest digest, String key, String value) {
        updateSegment(digest, key);
        updateSegment(digest, value);
    }

    private static void updateSegment(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.UTF_8));
        digest.update((byte) ':');
        digest.update(bytes);
        digest.update((byte) '\n');
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is required", failure);
        }
    }
}
