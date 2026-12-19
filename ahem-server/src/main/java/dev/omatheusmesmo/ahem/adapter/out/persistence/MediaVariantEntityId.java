package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class MediaVariantEntityId implements Serializable {

    @Column(name = "asset_id", nullable = false)
    public UUID assetId;

    @Column(name = "variant_name", nullable = false, length = 32)
    public String variantName;

    public MediaVariantEntityId() {
    }

    public MediaVariantEntityId(UUID assetId, String variantName) {
        this.assetId = assetId;
        this.variantName = variantName;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MediaVariantEntityId that)) {
            return false;
        }
        return Objects.equals(assetId, that.assetId) && Objects.equals(variantName, that.variantName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(assetId, variantName);
    }
}
