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

    @Column(nullable = false, unique = true, length = 64)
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

    @Column(name = "storage_path", nullable = false, length = 512)
    public String storagePath;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
