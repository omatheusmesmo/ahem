package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "media_asset")
public class MediaAssetEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    public UUID ownerUserId;

    @Column(nullable = false, length = 64)
    public String sha256;

    @Column(name = "original_filename", nullable = false, length = 512)
    public String originalFilename;

    @Column(name = "content_type", nullable = false, length = 128)
    public String contentType;

    @Column(name = "size_bytes", nullable = false)
    public long sizeBytes;

    public Integer width;

    public Integer height;

    @Column(name = "duration_ms")
    public Long durationMs;

    @Column(name = "video_codec", length = 32)
    public String videoCodec;

    @Column(name = "audio_codec", length = 32)
    public String audioCodec;

    @Column(name = "frame_rate")
    public Double frameRate;

    @Column(name = "min_frame_rate")
    public Double minFrameRate;

    @Column(name = "max_frame_rate")
    public Double maxFrameRate;

    @Column(name = "audio_sample_rate")
    public Integer audioSampleRate;

    @Column(name = "audio_channels")
    public Integer audioChannels;

    @Column(name = "storage_path", nullable = false, length = 512)
    public String storagePath;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "last_uploaded_at", nullable = false)
    public Instant lastUploadedAt;

    @Column(name = "purged_at")
    public Instant purgedAt;
}
