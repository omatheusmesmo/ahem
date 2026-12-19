package dev.omatheusmesmo.ahem.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "media_variant")
public class MediaVariantEntity extends PanacheEntityBase {

    @EmbeddedId
    public MediaVariantEntityId id;

    @Column(nullable = false, length = 64)
    public String sha256;

    @Column(name = "size_bytes", nullable = false)
    public long sizeBytes;

    @Column(name = "storage_path", nullable = false, length = 512)
    public String storagePath;
}
