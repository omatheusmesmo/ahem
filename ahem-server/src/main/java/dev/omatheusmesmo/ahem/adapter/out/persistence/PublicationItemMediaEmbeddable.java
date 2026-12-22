package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import dev.omatheusmesmo.ahem.domain.MediaRole;

@Embeddable
public class PublicationItemMediaEmbeddable {

    @Column(name = "media_asset_id", nullable = false)
    public UUID mediaAssetId;

    @Column(nullable = false)
    public int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public MediaRole role;

    @Column(name = "alt_text", length = 1000)
    public String altText;
}
