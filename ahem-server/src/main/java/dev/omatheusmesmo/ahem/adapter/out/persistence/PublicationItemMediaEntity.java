package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.MediaRole;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "publication_item_media")
public class PublicationItemMediaEntity extends PanacheEntityBase {

    @EmbeddedId
    public PublicationItemMediaId id;

    @Column(name = "media_asset_id", nullable = false)
    public UUID mediaAssetId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public MediaRole role;
}
